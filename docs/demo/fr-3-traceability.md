# FR-3 traceability walkthrough: concurrent transfers

This walkthrough traces FR-3 from the second brain, through the decision record and the implementation, to the tests and CI run that verify it (SE-5, Stage 4). Code links point to `main` at [`6c91908`](https://github.com/Oct8Hacker/financial-ledger-api/tree/6c91908b141cdc6e43738ec8b9c52603cea72bbd), the commit tagged `v0.3`.

## 1. Requirement

The [SRS](../SRS_Final.pdf) states FR-3 as safe concurrent transfers on the same wallet, with no race conditions. [ADR-002](../adr/ADR-002-concurrency.md#context) splits it into five parts:

| ID | Requirement |
|---|---|
| FR-3.1 | Concurrent postings on one wallet give the same final balances as some serial order: no lost update. |
| FR-3.2 | The balance check and the balance updates are atomic: concurrent debits never overdraw a wallet. |
| FR-3.3 | A failed transaction leaves no entries, no balance change and no stored success response. |
| FR-3.4 | Opposite-direction transfers between two wallets complete or are rejected cleanly, with no deadlock reaching the caller. |
| FR-3.5 | Concurrent inserts keep the tamper-evidence chain linear. |

## 2. Research (second brain)

- [Database locking & concurrency control](../../brain/resources/database-locking.md#how-it-applies-to-our-project) proposed the approach before any code existed:
  - lock both wallets with `SELECT … FOR UPDATE … ORDER BY id` before reading balances;
  - keep a `CHECK (balance >= 0)` safety net;
  - retry a whole transaction on `40P01` deadlocks.

  It also set the test idea: ten threads each withdrawing 30 from 100 must give exactly three successes.
- [Isolation levels](../../brain/resources/isolation-levels.md) explained why the wallet's dangerous anomaly is the lost update, and why Read Committed with `SELECT … FOR UPDATE` prevents it. [Testing concurrency & rollback](../../brain/resources/concurrency-testing.md) set the test method: one connection per thread, released together by a barrier, exact assertions, and a negative control that must fail.

## 3. Decision (ADR-002)

[ADR-002](../adr/ADR-002-concurrency.md) turned the research into rules:

- **Read Committed plus explicit row locks** ([§1](../adr/ADR-002-concurrency.md#1-isolation-level)).
- **One global lock order** ([§2](../adr/ADR-002-concurrency.md#2-the-global-lock-order)):
  1. every account the posting changes, in one `ORDER BY id FOR UPDATE` statement;
  2. the chain head (ADR-004);
  3. the idempotency row (ADR-003).

  Because A→B and B→A lock the same rows in the same order, the second waits instead of deadlocking (FR-3.4). The single chain head keeps the ledger linear (FR-3.5).
- **Timeouts and retries** ([§4](../adr/ADR-002-concurrency.md#4-timeouts-and-retries)):
  - `lock_timeout` is 2 s and `statement_timeout` 5 s, both answered with 503 and not retried;
  - deadlocks and serialization failures (`40P01`, `40001`) are retried at most twice, chosen by SQLState only.

## 4. Implementation

| Rule | Where |
|---|---|
| Lock order step 1: all accounts in one ordered `FOR UPDATE` | [`PostingRepository.lockAccounts`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/main/java/io/github/oct8hacker/ledger/posting/PostingRepository.java#L61-L71) |
| Per-transaction `lock_timeout` and `statement_timeout` | [`PostingRepository` L42–L43](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/main/java/io/github/oct8hacker/ledger/posting/PostingRepository.java#L42-L43) |
| Transfer: lock both wallets, then the chain head, then check funds under the locks (FR-3.2) | [`PostingTransaction` L124–L145](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/main/java/io/github/oct8hacker/ledger/posting/PostingTransaction.java#L124-L145) |
| Retry of a whole attempt as a fresh transaction | [`PostingService` `@Retryable`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/main/java/io/github/oct8hacker/ledger/posting/PostingService.java#L23) with [`SqlStateRetryPredicate`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/main/java/io/github/oct8hacker/ledger/posting/SqlStateRetryPredicate.java#L15) (`40P01`, `40001`) |

Merged in [PR #55](https://github.com/Oct8Hacker/financial-ledger-api/pull/55) (W3). Reviewed by OmAghera and coDEmaVEriCK06.

## 5. Tests

[`PostingConcurrencyIntegrationTest`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingConcurrencyIntegrationTest.java) is tagged `@Tag("FR-3")` and runs against real PostgreSQL:

| Test | Requirement | Shows |
|---|---|---|
| [`tenConcurrentTransfersOfThirtyFromAHundred`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingConcurrencyIntegrationTest.java#L72-L75), plus the 2 × 80 and 2 × 30 cases | FR-3.1, FR-3.2 | The brain note's test idea (10 × 30.00 from 100.00, in minor units): exactly three succeed and nothing is overdrawn |
| [`opposingTransfersBetweenTwoWalletsAllSucceedWithoutADeadlockReachingTheCaller`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingConcurrencyIntegrationTest.java#L78-L93) | FR-3.4 | A→B and B→A together, with no deadlock reaching the caller |
| [`concurrentDepositsAndTransfersKeepTheChainLinearAndGapFree`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingConcurrencyIntegrationTest.java#L96-L121) | FR-3.5 | The chain has no gap or fork under load |
| [`twoConcurrentReversalsOfOneTransferPostExactlyOne`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingConcurrencyIntegrationTest.java#L124-L138) | FR-4.4 | The same lock order also makes reversal at-most-once |

FR-3.3 (rollback leaves nothing) is covered in [`PostingServiceIntegrationTest`](https://github.com/Oct8Hacker/financial-ledger-api/blob/6c91908b141cdc6e43738ec8b9c52603cea72bbd/src/test/java/io/github/oct8hacker/ledger/posting/PostingServiceIntegrationTest.java), together with the DEF-03 regressions for unknown commit outcomes ([defect log](../testing/defect-log.md)).

## 6. Evidence

- **CI:** [run 46298882792](https://github.com/Oct8Hacker/financial-ledger-api/actions/runs/46298882792) on `6c91908` passed the full suite, including this class. The Surefire report is under **Artifacts** as `java-test-results`.
- **Under load (NFR-2):** 100 concurrent debits from one wallet gave 50 successes and 50 insufficient-funds rejections, with exact balances, twice ([load evidence](../testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads)).
- **Live:** part 4 of the [demo runbook](stage-4-demo.md#4-fr-3-concurrent-debits) shows the same rule over HTTP: two debits of 500 from 700 give one 201 and one 422, leaving 200 and 900.

## 7. The trade-off to mention

The single chain head that keeps the ledger linear (FR-3.5) also serializes every posting. It is the first suspect for the NFR-1 miss (p95 about 324–331 ms against 200 ms). Stage 4 records it as a known gap, owned by Taneesh-Bhojawala. The design favours correctness (a linear, verifiable chain) over posting throughput. The [Stage 3 review](../../brain/projects/stage-3-review.md) records the miss.
