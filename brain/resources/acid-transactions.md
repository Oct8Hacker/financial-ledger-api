---
title: "ACID transactions"
type: research
author: coDEmaVEriCK06
created: "2026-11-05"
updated: 2026-11-26
tags: [stage-1, research, transactions, postgresql]
requirements: [FR-1, FR-3, TQ-2]
sources:
  - https://www.postgresql.org/docs/current/tutorial-transactions.html
  - https://www.postgresql.org/docs/current/wal-intro.html
  - https://www.postgresql.org/docs/current/runtime-config-wal.html
  - https://www.postgresql.org/docs/current/ddl-constraints.html
  - https://www.postgresql.org/docs/current/sql-createtrigger.html
  - https://www.postgresql.org/docs/current/transaction-iso.html
  - https://en.wikipedia.org/wiki/ACID
status: draft
---

# ACID transactions

**Summary:** ACID means a transaction’s changes all happen or none do (atomicity), keep the database’s rules intact (consistency), stay hidden from other transactions until committed (isolation), and survive a crash once committed (durability). Every money movement in our ledger therefore runs inside one PostgreSQL transaction. Its four writes (two ledger entries, two balance updates) either all commit or all disappear, so a failure halfway can never make money vanish.

Research note for topic 6 (FR-1, FR-3, TQ-2). Part of [[stage-1-requirements]].

## Key points

### 1. What each letter means, with a ledger example

Running example: transfer ₹100 (10000 paise) from wallet A to wallet B. In our ledger this is four writes: insert a debit entry for A, insert a credit entry for B, update A's stored balance, update B's stored balance (see [[double-entry-bookkeeping]]).

| Letter | Meaning | Ledger example | How PostgreSQL provides it |
|---|---|---|---|
| **Atomicity** | All of a transaction's changes happen, or none of them do. | All four writes commit together, or none of them is visible. | Changes are logged in the WAL before the data files are written, and replayed after a crash (WAL page); if a failure prevents a transaction from completing, none of its steps affect the database (transactions tutorial). |
| **Consistency** | A transaction moves the database from one valid state to another, preserving its rules. | `CHECK (balance >= 0)`, foreign keys and a `UNIQUE` idempotency key hold before and after. | Constraints, checked on every insert and update, plus our own code for rules across rows (below). |
| **Isolation** | Concurrent transactions do not see each other's unfinished work. | A second transfer never reads A's balance halfway through the first one. | Changes are invisible to others until `COMMIT`: even at Read Committed, the default level, a query "never sees" uncommitted data (PostgreSQL docs, Transaction Isolation). Row locks with `SELECT ... FOR UPDATE` (see [[database-locking]]). |
| **Durability** | Once a commit is reported, it survives a crash or power loss. | A transfer the API reported as successful is never lost. | The commit is confirmed only after its WAL record is flushed to disk (`synchronous_commit = on`, the default). |

Notes on two of the letters:

- **Consistency is partly our job.** PostgreSQL's `CHECK` constraints can only look at the row being inserted or updated, not at other rows. So a rule that spans several rows, such as "this transaction's debits equal its credits", cannot be a `CHECK`. Our proposal: the one service function that writes ledger entries enforces it before `COMMIT`, and FR-5 reconciliation verifies it afterwards. A deferred constraint trigger, which runs at `COMMIT`, could also check it inside the database (an option to consider).
- **Durability depends on settings.** With `synchronous_commit = off`, the server confirms a commit before it is on disk, so the last few confirmed transactions can disappear after a crash (the database is not corrupted). `fsync = off` can corrupt the database. Our proposal: keep `synchronous_commit` at its default (`on`) and never turn `fsync` off.

### 2. What goes wrong in a transfer without atomicity

Without a transaction, each write commits on its own. What is left behind depends on where the process crashes:

- **After the first write (debit entry inserted):** there is an unmatched debit entry for A, but both stored balances are unchanged. A's stored balance (₹100) no longer matches the sum of A's ledger entries, and total debits ≠ total credits.
- **After the second write (A's balance updated):** A's stored balance drops to ₹0, as in the worked example in section 4. A's balance now matches its ledger entries, but B's credit entry and balance update never happened, so total debits ≠ total credits. ₹100 has left A and arrived nowhere. This is the "vanishing money" problem from the project brief.
- Every individual row looks valid, so nothing fails at the time. Only FR-5 reconciliation would reveal it later: it catches both cases, through the balance ≠ ledger-sum check and the debits ≠ credits check after the first write, and through the debits ≠ credits check after the second.

The same happens without a crash if a later write fails for any reason, such as a constraint violation.

### 3. How BEGIN, COMMIT and ROLLBACK work

- **Without `BEGIN`**, PostgreSQL runs each statement as its own transaction and commits it immediately. That is fine for a single statement, but a transfer is four.
- **`BEGIN`** starts a transaction block. The changes made inside it are not visible to other sessions yet.
- **`COMMIT`** makes all the changes permanent and visible to other sessions at once.
- **`ROLLBACK`** discards every change since `BEGIN`.
- **Errors abort the whole transaction.** If any statement inside the block fails, the transaction enters an aborted state and must be ended with `ROLLBACK` (or `ROLLBACK TO` a savepoint, to recover part of it). So half a transfer can never be committed by mistake.
- **Our pattern in code (our proposal):** `BEGIN`, lock the wallets with `SELECT ... FOR UPDATE`, do all the writes, `COMMIT`. On any exception, `ROLLBACK` explicitly and re-raise.

### 4. Worked example

Transfer ₹100 from A (₹100) to B (₹0). The process crashes after step 2.

| Step | Without a transaction (each statement commits on its own) | Inside `BEGIN ... COMMIT` |
|---|---|---|
| 1 | Insert debit entry for A (committed at once) | Insert debit entry for A (not yet visible) |
| 2 | Update A's balance to ₹0 (committed at once) | Update A's balance to ₹0 (not yet visible) |
| Crash | Steps 3 and 4 never run | `COMMIT` never runs |
| Result | A = ₹0, B = ₹0, one unmatched debit. ₹100 has vanished. | On restart, the unfinished transaction has no effect: A = ₹100, B = ₹0, no entries. Nothing was lost. |

## How it applies to our project

- Every operation that moves money (deposit, transfer, reversal) runs as **one** transaction. What rollback does to the idempotency key depends on the design still open in [[idempotency-keys]] (topic 10):
  - **Lock-and-wait:** the key row is created in the same transaction as the transfer, so a rollback removes the key too and a retry with the same key is still allowed.
  - **Claim-first:** the key row is committed as `in_progress` in its own transaction before the transfer starts, so it can still exist after the transfer rolls back. Either way, the failed transfer leaves no ledger entries, no balance changes and no recorded success response.
- The balance check and the writes happen inside the transaction, after the wallets are locked, so they see the same data ([[database-locking]]).
- Settings: keep `synchronous_commit` at its default (`on`) and never turn `fsync` off, and declare constraints in the schema: `CHECK (balance >= 0)`, `CHECK (amount > 0)` on ledger entries, `UNIQUE` on the idempotency key, and foreign keys.

### Test idea (TQ-2)

Make the transfer fail on purpose after at least one wallet balance update and before `COMMIT`, for example with a test hook that raises an exception after A's balance is updated. Then assert that both stored balances are back to their starting values, no ledger entry for that transfer exists, no success response was recorded for the idempotency key (and, with lock-and-wait, no key row exists at all), and reconciliation still reports `ok`. Failing only after the debit entry would test rollback of that one insert, not of a balance update. Details in topic 14.

## Open questions

- Should a rejected transfer (insufficient funds) still store an idempotency record, so a retry gets the same answer, or roll everything back? Decide with topic 10.
- Do we add a deferred constraint trigger to check debits = credits at `COMMIT`, or rely on the service function plus reconciliation?

## Sources

- PostgreSQL: Tutorial, Transactions. https://www.postgresql.org/docs/current/tutorial-transactions.html
- PostgreSQL: Write-Ahead Logging (WAL). https://www.postgresql.org/docs/current/wal-intro.html
- PostgreSQL: Write Ahead Log settings (`synchronous_commit`, `fsync`). https://www.postgresql.org/docs/current/runtime-config-wal.html
- PostgreSQL: Constraints. https://www.postgresql.org/docs/current/ddl-constraints.html
- PostgreSQL: CREATE TRIGGER (constraint triggers). https://www.postgresql.org/docs/current/sql-createtrigger.html
- PostgreSQL: Transaction Isolation (Read Committed never sees uncommitted data). https://www.postgresql.org/docs/current/transaction-iso.html
- Wikipedia: ACID. https://en.wikipedia.org/wiki/ACID

## Links

- Related: [[stage-1-requirements]], [[double-entry-bookkeeping]], [[database-locking]], [[idempotency-keys]]

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
