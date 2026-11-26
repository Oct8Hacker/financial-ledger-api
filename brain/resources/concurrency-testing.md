---
title: "Testing concurrency & rollback"
type: research
author: coDEmaVEriCK06
created: "2026-11-06"
updated: "2026-11-07"
tags: [stage-1, research, testing, concurrency, postgresql]
requirements: [FR-3, TQ-2, TQ-4, TQ-5]
sources:
  - https://docs.python.org/3/library/threading.html
  - https://docs.python.org/3/library/concurrent.futures.html
  - https://www.psycopg.org/psycopg3/docs/advanced/async.html
  - https://www.postgresql.org/docs/current/functions-info.html
  - https://www.postgresql.org/docs/current/monitoring-stats.html
  - https://www.postgresql.org/docs/current/runtime-config-client.html
  - https://www.postgresql.org/docs/current/transaction-iso.html
  - https://www.postgresql.org/docs/current/manage-ag-templatedbs.html
  - https://www.postgresql.org/docs/current/tutorial-transactions.html
  - https://docs.pytest.org/en/stable/how-to/fixtures.html
  - https://docs.pytest.org/en/stable/how-to/monkeypatch.html
  - https://martinfowler.com/articles/nonDeterminism.html
status: draft
---

# Testing concurrency & rollback

**Summary:** Concurrency tests must make transfers truly overlap (one connection per thread, released together by a barrier) and then assert exact outcomes, not just "no crash"; rollback tests inject a failure halfway through a transfer and prove nothing was saved. Tests stay reliable by waiting on conditions instead of sleeps, using timeouts everywhere, a fresh database per run, and a negative control that must fail.

Research note for topic 14 (FR-3, TQ-2, TQ-4, TQ-5). Part of [[stage-1-requirements]].

Stack assumption: Python with pytest (already used in the repository) and psycopg 3 for PostgreSQL. The stack ADR confirms this; the ideas hold for any stack.

## Key points

### 1. How to fire many parallel transfers in a test

- **One connection per simulated client.** A psycopg connection can be shared between threads, but its queries then run one at a time inside one transaction, so threads sharing it cannot race (psycopg 3, Concurrent operations). Our proposal: each simulated client opens its own connection.
- **Release them together with a barrier.** `threading.Barrier(n)` makes `n` threads wait until all have arrived, then releases them at once. Without it, threads often start one after another and the race never happens.
- **Collect results with a thread pool.** `ThreadPoolExecutor.submit` runs each transfer in a thread; `future.result(timeout=...)` returns the outcome or re-raises the error, so the test can count successes and rejections.
- **Use a fresh database for each run**, copied from a template database with `CREATE DATABASE ... TEMPLATE`; the copy fails if any other session is connected to the template (PostgreSQL, Template Databases; see topic 9). Wrapping each test in a transaction and rolling it back does not work here (transactions on other connections only see committed data: PostgreSQL, Transaction Isolation). Per-test rollback, as Fowler suggests, is still fine for single-connection tests.
- **End-to-end version:** the same idea with concurrent HTTP requests against the running server. This is what the `simulate-transfer` skill does.

### 2. What to assert

Assert exact outcomes, not just "no error":

- **Exact counts:** wallet A holds ₹100 and 10 threads each withdraw ₹30, so exactly 3 succeed and 7 are rejected for insufficient funds.
- **Exact balance of each wallet** involved, not only the total, because a correct total can hide two wrong wallets.
- **No negative balance** at any point (the `CHECK (balance >= 0)` constraint also enforces this).
- **No money created or lost, per currency:** for each currency separately, the sum of that currency's wallet balances plus that currency's funding account is unchanged, so INR is only ever compared with INR (draft FR-1.10, see [[representing-money]]).
- **Exactly one debit/credit entry pair per successful transfer**, and none for rejected ones (see [[double-entry-bookkeeping]]).
- **Reconciliation reports `ok`** after every scenario.
- **Idempotency:** five simultaneous requests with the same key post exactly one transfer. What the duplicates receive depends on the design, which is still open in [[idempotency-keys]]: with lock-and-wait, duplicates wait and then receive the original response; with claim-first, duplicates that arrive while the transfer is still running may receive 409 instead.

### 3. How to force a failure partway through and prove rollback (TQ-2)

- **Inject the failure after real writes, before COMMIT.** Our proposal: use pytest's `monkeypatch` (or a test hook in the transfer service) to raise an exception after A's debit entry has been inserted **and** A's balance has been updated, but before the transaction commits. Failing this late proves that writes already made inside the transaction are undone, not just that nothing was written.
- **Assert that nothing was saved:**
  - the API returns an error;
  - both balances are back to their starting values;
  - no ledger entry exists for that transfer;
  - no completed idempotency record or stored success response exists;
  - reconciliation still reports `ok`.
- **Then retry with the same idempotency key:** a retry with the same key is allowed and succeeds (topic 10's key-reservation design must allow this), because the failed attempt left no completed key behind.
- **Database-side variant:** make a write after A's balance update violate a constraint. The error puts the transaction in an aborted state, from which it can only be rolled back, completely or to a savepoint (PostgreSQL, Transactions; see [[acid-transactions]]), and the same assertions must hold.

### 4. How to keep these tests reliable

- **Never coordinate threads with `sleep()`.** Use the barrier to start them together.
- **Wait for a condition, not a time.** To test that T2 blocks on T1's `SELECT ... FOR UPDATE`, poll `pg_blocking_pids(t2_pid)` (or `wait_event_type = 'Lock'` in `pg_stat_activity`) until T2 is shown waiting on T1, and only then let T1 commit. Assert that T2 did not return before T1 committed.
- **Timeouts everywhere,** so a bug fails fast instead of hanging CI: on the barrier (`BrokenBarrierError`) and on every `future.result(timeout=...)` (`TimeoutError`); if a thread is joined with `join(timeout=...)`, check `is_alive()` afterwards, because `join` itself does not raise; and in PostgreSQL with `lock_timeout` and `statement_timeout`.
- **Isolate data:** a fresh database per run, fixed amounts, no state shared between tests.
- **Assert end states and invariants**, never the order in which threads happened to run.
- Our proposal: **repeat the race tests** many times (a loop or parametrized runs), because a rare race needs many runs to show up.
- Our proposal: **negative control:** run the withdrawal test against a deliberately unsafe version (plain `SELECT`, then a computed `UPDATE`), with a barrier between each thread's read and write so the race happens every time. It must fail with a lost update. If it passes, the test cannot detect races.
- Our reasoning: **a flaky concurrency test often points to a real race**; Fowler's advice is to quarantine flaky tests and fix the cause rather than rerun them.
- Our proposal: **mocks cannot prove locking or rollback.** These tests must run against real PostgreSQL.

### 5. Worked example: the test plan

| Scenario | How it is run | Assert |
|---|---|---|
| Competing withdrawals | A has ₹100; 10 threads each withdraw ₹30, released by a barrier, one connection each | Exactly 3 succeed, A = ₹10, 3 entry pairs, reconciliation `ok` |
| Opposite directions | Many A→B and B→A transfers at once; both wallets funded enough | No deadlock error, each wallet's exact expected balance, one entry pair per transfer, per-currency total (wallets plus that currency's funding account) unchanged |
| Same idempotency key | 5 identical requests released by a barrier | Exactly one transfer posted; lock-and-wait: duplicates wait and receive the original response; claim-first: duplicates arriving while it is still running may receive 409 (design open in [[idempotency-keys]]) |
| Blocking | A has ₹100; T1 locks A with `FOR UPDATE` and withdraws ₹80; T2 tries to withdraw ₹80; poll until T2 is waiting on T1; commit T1 | T2 returns only after T1 commits, sees ₹20, and is rejected for insufficient funds |
| Rollback (TQ-2) | Failure injected after A's debit entry is inserted and A's balance is updated, before COMMIT | Error; both balances back to their starting values; no ledger entry for that transfer; no completed idempotency record or stored success response; reconciliation `ok`; a retry with the same key is allowed and succeeds (topic 10's key-reservation design must allow this) |
| Negative control | Unsafe plain-`SELECT` version, barrier between read and write | Must fail with a lost update |

## How it applies to our project

- These scenarios become the FR-3 and TQ-2/TQ-4 tests. Our proposal: tag each test with the requirement it proves (for example a pytest marker `@pytest.mark.req("FR-3")`), so the traceability matrix (SE-5) can be generated from the tests.
- CI (TQ-5) runs them against a fresh PostgreSQL database in a service container (topic 9).
- The `simulate-transfer` skill reuses the same assertions end to end, through the HTTP API.
- The locking and isolation choices being tested are in [[database-locking]] and topic 7.

## Open questions

- How many repetitions of the race tests in CI versus locally, given CI time?
- How many threads per scenario?
- Do we also run the HTTP end-to-end concurrency tests in CI, or only through `simulate-transfer`?
- psycopg 3 directly or through SQLAlchemy? (Stack ADR.)

## Sources

- Python: threading (Barrier, Thread.join). https://docs.python.org/3/library/threading.html
- Python: concurrent.futures (ThreadPoolExecutor). https://docs.python.org/3/library/concurrent.futures.html
- psycopg 3: Concurrent operations. https://www.psycopg.org/psycopg3/docs/advanced/async.html
- PostgreSQL: System Information Functions, §9.27.1 Session Information Functions, Table 9.71 (pg_blocking_pids). https://www.postgresql.org/docs/current/functions-info.html#FUNCTIONS-INFO-SESSION
- PostgreSQL: The Cumulative Statistics System, §27.2.3 pg_stat_activity (https://www.postgresql.org/docs/current/monitoring-stats.html#MONITORING-PG-STAT-ACTIVITY-VIEW) and Table 27.4 Wait Event Types, incl. `Lock` (https://www.postgresql.org/docs/current/monitoring-stats.html#WAIT-EVENT-TABLE)
- PostgreSQL: Client Connection Defaults, §19.11.1 Statement Behavior (lock_timeout, statement_timeout). https://www.postgresql.org/docs/current/runtime-config-client.html#RUNTIME-CONFIG-CLIENT-STATEMENT
- PostgreSQL: Transaction Isolation, §13.2.1 Read Committed Isolation Level. https://www.postgresql.org/docs/current/transaction-iso.html#XACT-READ-COMMITTED
- PostgreSQL: Template Databases, §22.3 (template clone, topic 9). https://www.postgresql.org/docs/current/manage-ag-templatedbs.html
- PostgreSQL: Transactions, §3.4 (aborted state after an error; see [[acid-transactions]]). https://www.postgresql.org/docs/current/tutorial-transactions.html
- pytest: Fixtures. https://docs.pytest.org/en/stable/how-to/fixtures.html
- pytest: monkeypatch. https://docs.pytest.org/en/stable/how-to/monkeypatch.html
- Martin Fowler: Eradicating Non-Determinism in Tests. https://martinfowler.com/articles/nonDeterminism.html

## Links

- Related: [[stage-1-requirements]], [[database-locking]], [[idempotency-keys]], [[double-entry-bookkeeping]], [[acid-transactions]], [[representing-money]]
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
