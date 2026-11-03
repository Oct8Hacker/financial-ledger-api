---
title: "Database locking & concurrency control"
type: research
author: coDEmaVEriCK06
created: "2026-11-03"
updated: "2026-11-03"
tags: [stage-1, research, concurrency, sqlite, postgresql]
requirements: [FR-3]
sources:
  - https://www.sqlite.org/lang_transaction.html
  - https://www.sqlite.org/isolation.html
  - https://www.sqlite.org/wal.html
  - https://www.postgresql.org/docs/current/explicit-locking.html
  - https://docs.python.org/3/library/sqlite3.html#transaction-control
  - https://www.sqlite.org/pragma.html#pragma_busy_timeout
  - https://www.sqlite.org/c3ref/busy_handler.html
  - https://www.sqlite.org/pragma.html#pragma_journal_mode
  - https://www.postgresql.org/docs/current/errcodes-appendix.html
status: draft
---

# Database locking & concurrency control

**Summary:** SQLite allows only one writer, so every money-moving transaction starts with BEGIN IMMEDIATE plus a busy timeout, which makes concurrent transfers queue instead of corrupting balances. PostgreSQL gets the same safety per row with SELECT … FOR UPDATE in a fixed lock order. We recommend pessimistic locking for v1.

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
- **WAL mode** lets readers and the writer run without blocking each other, and each reader sees a snapshot of the database taken when its read transaction started. It is still one writer at a time, so WAL does not replace `BEGIN IMMEDIATE`: we need both. WAL needs a database file (in-memory databases cannot use it). `synchronous=FULL` makes a committed transfer survive a power cut.
- **Python note:** the `sqlite3` module silently opens DEFERRED transactions by default. We turn that off (`isolation_level=None`, or `autocommit=True` in Python 3.12+) and write `BEGIN IMMEDIATE` ourselves.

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
  - PostgreSQL detects this and aborts one of them with error `40P01`. Prevention: always lock wallets in the same order (ascending ID, hence `ORDER BY id` above).
  - SQLite's version: two DEFERRED transactions both read, then both try to write, and one gets `SQLITE_BUSY` immediately. `BEGIN IMMEDIATE` avoids this because the lock is taken before any read.
- **"database is locked" (`SQLITE_BUSY`)** happens when a connection waited longer than `busy_timeout`, or in the DEFERRED upgrade conflict above.
- **Our proposal: Retrying:**
  - Retry the whole transaction from `BEGIN`, never just the failed statement.
  - Limit it to a few attempts (say 3) with a short pause between them.
  - If it still fails, return `503` so the client can retry later.
  - Retrying is safe only because of idempotency keys: a retried transfer can never charge twice (topic 10).

### Worked example

Wallet A has ₹100 (10000 paise). Two requests each withdraw ₹80 (8000 paise) at the same moment.

| Step | Unsafe: read and write in separate transactions (Python sqlite3's default) | Safe: `BEGIN IMMEDIATE` |
|---|---|---|
| 1 | T1 reads ₹100 | T1 takes the write lock |
| 2 | T2 reads ₹100 | T2 waits at `BEGIN` |
| 3 | T1 checks 100 ≥ 80, writes ₹20, commits | T1 reads ₹100, writes ₹20, commits |
| 4 | T2 checks its stale 100 ≥ 80 and tries to write | T2 gets the lock and reads ₹20 |
| Result | T2 writes a balance calculated from its stale read, so ₹160 is paid out of ₹100 (lost update). | T2 is rejected with insufficient funds. Final balance ₹20. |

Inside a single DEFERRED transaction this can't happen, because SQLite is always serializable. T2's write would instead fail with SQLITE_BUSY ('database is locked'). So DEFERRED is safe but fails randomly under load; IMMEDIATE is safe and queues.

## How it applies to our project

- **Version 1 recommendation (SQLite):** WAL mode, `BEGIN IMMEDIATE` for every transaction that moves money, `busy_timeout` of 5 seconds, `synchronous=FULL`, and `CHECK (balance >= 0)` on wallet balances.
- **PostgreSQL alternative:** `SELECT ... FOR UPDATE` with locks taken in ascending wallet ID order, plus the same `CHECK`.
- The final choice between them belongs to topic 9 and the stack ADR.
- This is how we meet FR-3. The concurrency tests for TQ-4 (topic 14) prove it.

### Test idea

Fund a wallet with ₹100. Release 10 threads at once, each with its own database connection and synchronised with a `threading.Barrier`, each withdrawing ₹30. Expect exactly 3 successes, a final balance of exactly ₹10, and no negative balance at any point. Run it many times. The same test against a version that reads and writes in separate transactions should fail (lost update), which proves the test can detect the race.

## Open questions

- What `busy_timeout` and retry count should we use?
- SQLite or PostgreSQL? Topic 9 and the stack ADR decide.

## Sources

- SQLite: Transactions. https://www.sqlite.org/lang_transaction.html
- SQLite: Isolation in SQLite. https://www.sqlite.org/isolation.html
- SQLite: Write-Ahead Logging. https://www.sqlite.org/wal.html
- PostgreSQL: Explicit Locking (Row-Level Locks). https://www.postgresql.org/docs/current/explicit-locking.html
- Python: sqlite3, Transaction control. https://docs.python.org/3/library/sqlite3.html#transaction-control
- SQLite: PRAGMA busy_timeout (busy_timeout). https://www.sqlite.org/pragma.html#pragma_busy_timeout
- SQLite: Register a callback to handle SQLITE_BUSY errors (the busy handler is skipped when waiting could deadlock, so SQLITE_BUSY returns immediately). https://www.sqlite.org/c3ref/busy_handler.html
- SQLite: PRAGMA journal_mode (in-memory databases use MEMORY or OFF journal mode, not WAL). https://www.sqlite.org/pragma.html#pragma_journal_mode
- PostgreSQL: Appendix A, Error Codes (40P01 deadlock_detected). https://www.postgresql.org/docs/current/errcodes-appendix.html

## Links

- Related: [[stage-1-requirements]], [[double-entry-bookkeeping]], [[idempotency-keys]]
