---
title: "Database locking & concurrency control"
type: research
author: coDEmaVEriCK06
created: "2026-11-03"
updated: "2026-11-26"
tags: [stage-1, research, concurrency, sqlite, postgresql]
requirements: [FR-3]
sources:
  - https://www.sqlite.org/lang_transaction.html
  - https://www.sqlite.org/isolation.html
  - https://www.sqlite.org/wal.html
  - https://www.sqlite.org/lockingv3.html
  - https://www.postgresql.org/docs/current/explicit-locking.html
  - https://docs.python.org/3/library/sqlite3.html#transaction-control
  - https://docs.python.org/3/library/sqlite3.html#transaction-control-via-the-autocommit-attribute
  - https://www.sqlite.org/pragma.html#pragma_busy_timeout
  - https://www.sqlite.org/c3ref/busy_handler.html
  - https://www.sqlite.org/pragma.html#pragma_journal_mode
  - https://www.postgresql.org/docs/current/errcodes-appendix.html
  - https://www.postgresql.org/docs/current/transaction-iso.html
status: draft
---

# Database locking & concurrency control

**Summary:** PostgreSQL locks individual rows, so every money-moving transaction locks the wallets it touches with SELECT ... FOR UPDATE, always in ascending wallet-ID order, which makes concurrent transfers on the same wallet queue instead of corrupting balances and prevents deadlocks between transfers in opposite directions, provided every code path locks rows in the same order. SQLite (one writer, BEGIN IMMEDIATE) was the considered alternative. We use pessimistic locking.

Research note for topic 8 (FR-3: concurrent balance mutability). Part of [[stage-1-requirements]].

## Key points

### 1. How SQLite serializes writers

- SQLite allows **exactly one writer at a time for the whole database**. There may be any number of readers.
- A transaction can start in three modes:
  - `BEGIN DEFERRED` (default) takes no lock until the first operation (first read or write).
  - `BEGIN IMMEDIATE` takes the write lock at `BEGIN`.
  - `BEGIN EXCLUSIVE` behaves like IMMEDIATE in WAL mode.
- **DEFERRED is a poor fit for a transfer.** The transaction reads the balance as a reader, then tries to write. If another connection committed in between, the upgrade to a writer fails at once with `SQLITE_BUSY`. Waiting cannot fix it, because the balance it read is already stale, so the whole transaction must be redone.
- **`BEGIN IMMEDIATE` fixes this.** With a busy timeout set, a second transfer waits at `BEGIN` until the first commits (without one, it fails immediately with SQLITE_BUSY), then reads the fresh balance. Transfers queue one after another.
- **`busy_timeout`** is how long a connection waits for a lock before giving up with `SQLITE_BUSY`. We would set about 5 seconds.
- **WAL mode** lets readers and the writer run without blocking each other, and each reader sees a snapshot of the database taken when its read transaction started. WAL is still one writer at a time, so it does not replace `BEGIN IMMEDIATE`. `BEGIN IMMEDIATE` works with or without WAL; WAL improves reader/writer concurrency: in the default rollback-journal mode readers are blocked while the writer commits (or earlier, if its memory cache fills up), while in WAL mode they are not blocked even during the commit. WAL needs a database file (in-memory databases cannot use it). `synchronous=FULL` makes a committed transfer survive a power cut.
- **Python note:** the `sqlite3` module silently opens DEFERRED transactions by default. We turn that off (`isolation_level=None`, or `autocommit=True` in Python 3.12+) and write `BEGIN IMMEDIATE` ourselves. With `autocommit=True`, `conn.commit()` and `conn.rollback()` do nothing, so we run `COMMIT` and `ROLLBACK` as SQL statements (Python docs, sqlite3, "Transaction control via the autocommit attribute").

### 2. How `SELECT ... FOR UPDATE` works in PostgreSQL

- PostgreSQL allows many writers at once and locks **individual rows**, not the whole database.
- `SELECT ... FOR UPDATE` locks the returned rows until the transaction ends. Other transactions that try to update or lock those rows wait. Plain SELECT is not blocked by these locks.
- A transfer locks both wallets first, then checks and updates:

  ```sql
  BEGIN;
  SELECT id, balance FROM wallets WHERE id IN (:from, :to) ORDER BY id FOR UPDATE;
  -- check the balance, insert ledger entries, update balances
  COMMIT;
  ```

- **The balance check sees fresh data.** In PostgreSQL's default isolation level, Read Committed, a `SELECT ... FOR UPDATE` that had to wait for another transaction does not return the row as it was when the statement started. Once the other transaction commits, the waiting statement re-checks its `WHERE` clause against the newest committed version of the row and locks and returns that version. So the balance check that runs after the lock always works on the latest committed balance (PostgreSQL docs, Transaction Isolation, Read Committed section).
- Only the two wallets involved are locked, so transfers between other wallets run in parallel. This is PostgreSQL's main advantage over SQLite.

### 3. Optimistic or pessimistic locking

- **Pessimistic:** lock first, then read and write (`BEGIN IMMEDIATE`, `FOR UPDATE`).
- **Optimistic:** take no lock, and check at write time that nothing changed, either with a version column or a conditional update such as `UPDATE wallets SET balance = balance - :amt WHERE id = :id AND balance >= :amt`. If zero rows changed, retry or reject.
- **Our proposal: pessimistic.**
  - Many transfers hitting the same wallet is exactly what FR-3 asks us to handle, and optimistic locking would keep failing and retrying in that case.
  - It is simpler to reason about, test and explain.
  - SQLite allows one writer anyway, so optimistic locking gains nothing there.
- As a safety net, the table also gets `CHECK (balance >= 0)`, so even a bug cannot create a negative balance.

### 4. Deadlocks, "database is locked" and retries

- **Deadlock:** T1 holds wallet A and waits for B, while T2 holds B and waits for A. Neither can continue.
  - PostgreSQL detects this and aborts one of them with error `40P01`. Prevention: locking wallets in ascending ID order (hence `ORDER BY id` above) prevents deadlocks between transfers in opposite directions, provided every code path (transfers, deposits, reversals) locks rows in the same ascending-ID order.
  - SQLite's version: two DEFERRED transactions both read, then both try to write, and one gets `SQLITE_BUSY` immediately. `BEGIN IMMEDIATE` avoids this because the lock is taken before any read.
- **"database is locked" (`SQLITE_BUSY`)** happens when a connection waited longer than `busy_timeout`, or in the DEFERRED upgrade conflict above.
- **Our proposal: Retrying.** There are two different cases:
  - **(a) Server retry after `deadlock_detected` (`40P01`).** PostgreSQL rolled the transaction back, so nothing was committed and retrying from `BEGIN` is safe.
    - Retry the whole transaction from `BEGIN`, never just the failed statement.
    - Limit it to a few attempts (say 3) with a short pause between them.
    - If it still fails, return `503` so the client can retry later.
  - **(b) Client retry after a lost response.** The transfer committed, but the client never saw the reply. Retrying with the same idempotency key and payload returns the original stored result instead of running the transfer again (topic 10, [[idempotency-keys]]).
  - **Our proposal:** the transfer and its idempotency record (key, request hash, response) are written in the same transaction, so they commit or roll back together.

### Worked example

Wallet A has ₹100 (10000 paise). Two requests each withdraw ₹80 (8000 paise) at the same moment.

| Step | Unsafe: plain `SELECT`, then `UPDATE` with a balance computed in the application (no `FOR UPDATE`) | Safe: PostgreSQL `SELECT ... FOR UPDATE` |
|---|---|---|
| 1 | T1 reads ₹100 | T1 runs `SELECT ... FOR UPDATE` on wallet A and reads ₹100 |
| 2 | T2 reads ₹100 | T2's `SELECT ... FOR UPDATE` on wallet A waits |
| 3 | T1 checks 100 ≥ 80, writes ₹20, commits | T1 checks 100 ≥ 80, writes ₹20, commits |
| 4 | T2 checks its stale 100 ≥ 80 and writes ₹20 (100 − 80) | T2 gets the lock and reads ₹20 |
| Result | T2 overwrites T1's write with a balance calculated from its stale read, so ₹160 is paid out of ₹100 (lost update). | T2 is rejected with insufficient funds. Final balance ₹20. |

SQLite's equivalent of the safe column is `BEGIN IMMEDIATE`: T2 waits at `BEGIN` instead of at the `SELECT` (see §1). Inside a single DEFERRED SQLite transaction the lost update can't happen either, because SQLite is always serializable: T2's write would instead fail with SQLITE_BUSY ('database is locked'). So DEFERRED is safe but fails randomly under load; IMMEDIATE is safe and queues.

## How it applies to our project

- **Version 1 design (PostgreSQL). Our proposal:**
  - Every transaction that moves money locks both wallets with `SELECT ... FOR UPDATE ... ORDER BY id` before reading balances.
  - `CHECK (balance >= 0)` on wallet balances as a safety net.
  - On `deadlock_detected` (`40P01`), the server retries the whole transaction from `BEGIN`, at most 3 times, then returns `503`. This is safe because PostgreSQL rolled the failed transaction back, so nothing was committed.
  - If a transfer committed but the client lost the response, the client retries with the same idempotency key and payload and gets the original stored result back ([[idempotency-keys]]).
  - Our proposal: the transfer and its idempotency record (key, request hash, response) are written in the same transaction, so they commit or roll back together.
- This is how we meet FR-3. The concurrency tests for TQ-4 (topic 14) prove it.

### Considered alternative: SQLite

- `BEGIN IMMEDIATE` for every transaction that moves money, `busy_timeout` of 5 seconds, `synchronous=FULL`, and the same `CHECK (balance >= 0)`, with WAL mode on for better reader/writer concurrency.
- WAL is still one writer at a time, so it does not replace `BEGIN IMMEDIATE`. `BEGIN IMMEDIATE` works with or without WAL; WAL improves reader/writer concurrency: in the default rollback-journal mode readers are blocked while the writer commits (or earlier, if its memory cache fills up), while in WAL mode they are not blocked even during the commit.
- Why not chosen: the team decided on PostgreSQL, and SQLite allows only one writer for the whole database, so unrelated transfers cannot run in parallel.

### Test idea

Fund a wallet with ₹100. Release 10 threads at once, each with its own database connection and synchronised with a `threading.Barrier`, each withdrawing ₹30. Expect exactly 3 successes, a final balance of exactly ₹10, and no negative balance at any point. Run it many times.

Also run transfers in opposite directions at the same moment (A→B and B→A, many pairs). Fund both wallets enough that no transfer is rejected for insufficient funds. Expect every transfer to complete with no `40P01` deadlock, each wallet's exact expected balance, and exactly one debit/credit entry pair per successful transfer, which shows the `ORDER BY id` lock ordering prevents deadlocks between transfers in opposite directions.

Negative control: the same tests against a version that uses a plain `SELECT` and then an `UPDATE` with a balance computed in the application (no `FOR UPDATE`) must show a lost update, which proves the tests can detect the race. Force both requests to read before either writes (e.g. a barrier/hook between the read and the write), so the race happens every run.

## Open questions

- How many retries after a deadlock, and with what pause between them?
- Isolation level: Read Committed + `FOR UPDATE` (our proposal) vs Serializable with retries.
- What `lock_timeout` value should we use?

## Sources

- SQLite: Transactions. https://www.sqlite.org/lang_transaction.html
- SQLite: Isolation in SQLite. https://www.sqlite.org/isolation.html
- SQLite: Write-Ahead Logging. https://www.sqlite.org/wal.html
- SQLite: File Locking And Concurrency In SQLite Version 3 (new readers may start while a RESERVED lock is held; writing the database file at commit needs PENDING then EXCLUSIVE, which block readers). https://www.sqlite.org/lockingv3.html
- PostgreSQL: Explicit Locking (Row-Level Locks). https://www.postgresql.org/docs/current/explicit-locking.html
- Python: sqlite3, Transaction control. https://docs.python.org/3/library/sqlite3.html#transaction-control
- Python: sqlite3, Transaction control via the autocommit attribute (with `autocommit=True`, `commit()` and `rollback()` do nothing). https://docs.python.org/3/library/sqlite3.html#transaction-control-via-the-autocommit-attribute
- SQLite: PRAGMA busy_timeout (busy_timeout). https://www.sqlite.org/pragma.html#pragma_busy_timeout
- SQLite: Register a callback to handle SQLITE_BUSY errors (the busy handler is skipped when waiting could deadlock, so SQLITE_BUSY returns immediately). https://www.sqlite.org/c3ref/busy_handler.html
- SQLite: PRAGMA journal_mode (in-memory databases use MEMORY or OFF journal mode, not WAL). https://www.sqlite.org/pragma.html#pragma_journal_mode
- PostgreSQL: Appendix A, Error Codes (40P01 deadlock_detected). https://www.postgresql.org/docs/current/errcodes-appendix.html
- PostgreSQL: Transaction Isolation, 13.2.1 Read Committed Isolation Level (a waiting `SELECT FOR UPDATE` locks and returns the updated version of the row). https://www.postgresql.org/docs/current/transaction-iso.html

## Links

- Related: [[stage-1-requirements]], [[double-entry-bookkeeping]], [[idempotency-keys]]

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Cited by [ADR-003](../../docs/adr/ADR-003-idempotency.md)
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
