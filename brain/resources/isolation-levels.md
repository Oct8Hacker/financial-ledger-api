---
title: "Isolation levels & anomalies"
type: research
author: coDEmaVEriCK06
created: "2026-11-06"
updated: "2026-11-26"
tags: [stage-1, research, concurrency, isolation, postgresql, sqlite]
requirements: [FR-3]
sources:
  - https://www.postgresql.org/docs/current/transaction-iso.html
  - https://www.sqlite.org/isolation.html
  - https://en.wikipedia.org/wiki/Isolation_(database_systems)
  - https://en.wikipedia.org/wiki/Snapshot_isolation
  - https://www.microsoft.com/en-us/research/publication/a-critique-of-ansi-sql-isolation-levels/
  - https://www.microsoft.com/en-us/research/wp-content/uploads/2016/02/tr-95-51.pdf
status: draft
---

# Isolation levels & anomalies

**Summary:** Isolation levels decide which concurrency anomalies a database allows; for a wallet the dangerous one is the lost update. PostgreSQL defaults to Read Committed and never allows dirty reads; we stay at Read Committed and prevent lost updates with SELECT ... FOR UPDATE and constraints, while SQLite is effectively serializable because it has only one writer.

Research note for topic 7 (FR-3). Part of [[stage-1-requirements]].

## Key points

### 1. The anomalies

Running example: wallet A holds ₹100 (10000 paise).

- **Dirty read:** a transaction reads data written by another transaction that has not committed yet. If that transaction rolls back, the reader acted on money that never existed.
- **Nonrepeatable read:** a transaction reads A's balance twice and gets different values, because another transaction committed a change in between.
- **Phantom read:** a transaction reruns a query with a condition and gets a different set of rows, because another transaction committed new rows in between. In a ledger: T1 selects "ledger entries for wallet A" and sees three rows; T2 commits a new entry for A; T1 runs the same query again and now sees four rows.
- **Lost update:** two transactions read the same row, both compute a new value from what they read, and both write it. The second write wipes out the first. In a wallet: both read ₹100, both withdraw ₹80 and write ₹20, so ₹160 is paid out but the balance only shows one withdrawal.
- **Write skew:** two transactions read the same data, then each writes a **different** row. Each write is valid alone, but together they break a rule. Example: a hypothetical rule "a user's two wallets together must hold at least ₹100", both wallets at ₹100. T1 sees a total of ₹200 and withdraws ₹75 from wallet 1 (₹125 would remain, so the check passes); T2 sees the same total and withdraws ₹75 from wallet 2 (the same check passes). Neither touched the other's row, so both commit. Each wallet ends at ₹25, still positive, but the combined balance is ₹50, which breaks the ₹100 combined minimum. (Definition as in Wikipedia, Snapshot isolation, and Berenson et al.; the amounts are our own example.)
- **Serialization anomaly** (PostgreSQL's general term): a set of transactions commits successfully, but the result could not have come from running them one at a time in any order. Lost updates and write skew are examples (our reading of the definitions).

Dirty, nonrepeatable and phantom reads are the phenomena in the SQL standard's table. Lost update and write skew were formally defined later, in Berenson et al. (1995).

### 2. Which isolation level prevents which anomaly

The SQL standard's table, with PostgreSQL's actual behaviour:

| Level | Dirty read | Nonrepeatable read | Phantom read | Serialization anomaly |
|---|---|---|---|---|
| Read Uncommitted | Allowed by the standard, not in PostgreSQL | Possible | Possible | Possible |
| Read Committed | Not possible | Possible | Possible | Possible |
| Repeatable Read | Not possible | Not possible | Allowed by the standard, not in PostgreSQL | Possible |
| Serializable | Not possible | Not possible | Not possible | Not possible |

How each PostgreSQL level behaves:

- **Read Committed:** each statement sees data committed before that statement started. `UPDATE` and `SELECT ... FOR UPDATE` wait for a concurrent updater and then work on the newest row version (see [[database-locking]]). A lost update is possible if the application reads a balance with a plain `SELECT` and writes back a value it computed itself (Berenson et al. show Read Committed allows lost updates, P4; PostgreSQL's page does not use the term).
- **Repeatable Read:** the whole transaction sees one snapshot taken at its first statement other than a transaction-control statement such as BEGIN. If it tries to update a row that another transaction changed after that snapshot, it fails with "could not serialize access due to concurrent update", and the application must retry. PostgreSQL's Repeatable Read is snapshot isolation (Wikipedia, Snapshot isolation); Berenson et al. show snapshot isolation prevents lost updates (P4, first-committer-wins) but allows write skew (A5B). PostgreSQL itself only says serialization anomalies remain possible at this level.
- **Serializable:** PostgreSQL makes the result match some one-at-a-time order, and aborts a transaction with a serialization failure (SQLSTATE `40001`) when it detects a dangerous pattern. The application must retry. Write skew is prevented.

### 3. Defaults

- **PostgreSQL:** Read Committed. Read Uncommitted behaves like Read Committed, so dirty reads never happen in PostgreSQL.
- **SQLite:** transactions between separate connections are serializable, because only one writer exists at a time. In WAL mode a reader sees a snapshot taken when its read started. Dirty reads are only possible in shared-cache mode with `PRAGMA read_uncommitted`, which we do not use. Within a single connection there is no isolation: it sees its own uncommitted changes.

## How it applies to our project

| Anomaly | Risk for our ledger | How we are protected |
|---|---|---|
| Dirty read | Acting on a transfer that later rolls back | Never possible in PostgreSQL |
| Nonrepeatable read | A balance changing between two reads | We read each balance once, after locking it with `SELECT ... FOR UPDATE` |
| Phantom read | A transaction reads "ledger entries for wallet A" twice and the second read includes a row committed in between | Read the entries once per transaction; for multi-read work such as reconciliation (FR-5), use a Repeatable Read snapshot so every query sees the same rows |
| Race to claim a missing idempotency key | Two requests both check "does this idempotency key exist?", both see no, and both try to process the transfer | Our proposal: a `UNIQUE` constraint on the key, so the second insert fails at any isolation level ([[idempotency-keys]]) |
| Lost update | The main danger: two withdrawals from the same wallet | Our proposal: `SELECT ... FOR UPDATE` at Read Committed, plus `CHECK (balance >= 0)` |
| Write skew | Only with a rule across several rows | Not in version 1: our only balance rule is per wallet, and transfers lock the rows they change. It would matter for version 2 features such as holds or limits across wallets. |

**Our proposal:** stay at PostgreSQL's default, Read Committed, and prevent lost updates with `SELECT ... FOR UPDATE` and constraints. Considered alternative: run money-moving transactions at Serializable. It is simpler to reason about, but every transaction must be ready to retry on `40001`, and PostgreSQL notes that serialization failures can increase in some cases (e.g. sequential scans, or predicate locks being combined when the lock table runs short of memory), and recommends limiting active connections for performance in a busy system.

### Test idea

Run the two-withdrawal scenario three ways. In cases 1 and 2, both transactions are forced to read before either writes:

1. Read Committed with a plain `SELECT` and a computed write: expect a lost update (the negative control).
2. Repeatable Read with the same code: expect the second transaction to fail with a serialization error, and the final balance to be correct.
3. Read Committed with `SELECT ... FOR UPDATE`: T1 locks A and withdraws ₹80; T2 runs `FOR UPDATE` on A. Before letting T1 commit, confirm T2 is actually waiting on T1's lock: poll `pg_blocking_pids(<T2 pid>)` until it includes T1's pid (approach detailed in topic 14). Then commit T1, and verify T2 sees ₹20 and is rejected for insufficient funds.

Full concurrency-test details are in topic 14.

## Open questions

- Do we stay at Read Committed + `FOR UPDATE`, or switch money-moving transactions to Serializable with retries? (Also open in [[database-locking]].)
- In version 2, which features would introduce cross-row rules (and so write-skew risk)?

## Sources

- PostgreSQL: Transaction Isolation. https://www.postgresql.org/docs/current/transaction-iso.html
- SQLite: Isolation In SQLite. https://www.sqlite.org/isolation.html
- Wikipedia: Isolation (database systems). https://en.wikipedia.org/wiki/Isolation_(database_systems)
- Wikipedia: Snapshot isolation. https://en.wikipedia.org/wiki/Snapshot_isolation
- Berenson et al., "A Critique of ANSI SQL Isolation Levels" (SIGMOD 1995). https://www.microsoft.com/en-us/research/publication/a-critique-of-ansi-sql-isolation-levels/ (PDF: https://www.microsoft.com/en-us/research/wp-content/uploads/2016/02/tr-95-51.pdf)

## Links

- Related: [[stage-1-requirements]], [[acid-transactions]], [[database-locking]], [[idempotency-keys]], [[double-entry-bookkeeping]]
- Cited by [ADR-003](../../docs/adr/ADR-003-idempotency.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
