# FR-5 walkthrough: reconciliation and the hash chain

**Presenter:** OmAghera

Start with the FR-5 requirement in the [SRS](SRS_Final.pdf). The API must reconcile the ledger on one consistent, read-only snapshot and report the result of each check.

## Follow the requirement through the repository

| Stop | What to show |
|---|---|
| [Brain note: ledger-hash-chain](../brain/resources/ledger-hash-chain.md) | A keyed hash binds an entry’s canonical fields to the preceding hash. An independent checkpoint gives the verifier a reference outside the database. |
| [ADR-004: Tamper evidence](adr/ADR-004-tamper-evidence.md) | The team chose HMAC-SHA256, a single chain head, atomic postings, and independently retained checkpoints. The ADR specifies the data format, verification order, and detection limits. |
| W5: [PR #48](https://github.com/Oct8Hacker/financial-ledger-api/pull/48) and [JdbcLedgerChain](../src/main/java/io/github/oct8hacker/ledger/chain/JdbcLedgerChain.java) | Show `lockHead()`, `append()`, and `advanceHead()`. The posting transaction writes the debit and credit in sequence with balance updates. The [checkpoint writer](../src/main/java/io/github/oct8hacker/ledger/chain/CheckpointWriter.java) verifies a committed tip before publishing it. |
| W6: [PR #50](https://github.com/Oct8Hacker/financial-ledger-api/pull/50) and [ReconciliationService](../src/main/java/io/github/oct8hacker/ledger/reconciliation/ReconciliationService.java) | The [controller](../src/main/java/io/github/oct8hacker/ledger/reconciliation/ReconciliationController.java) authorizes the request and captures the checkpoint files. The service runs the four checks in a read-only Repeatable Read transaction. [LedgerChainAudit](../src/main/java/io/github/oct8hacker/ledger/chain/LedgerChainAudit.java) verifies sequence, predecessor hashes, HMACs, checkpoints, and the stored chain head. |
| [ReconciliationIntegrationTest](../src/test/java/io/github/oct8hacker/ledger/reconciliation/ReconciliationIntegrationTest.java) | Open `cleanLedgerUsesOneReadOnlyRepeatableReadSnapshot` for snapshot semantics and `verifiesPostedPairAndIncludesEmptyWallet` for valid entries. Open `missingCheckpointedSuffixFailsEvenWhenTotalsAndHeadAgree` to explain why balance checks alone cannot establish chain integrity. `reportsWholeMiddleGapAndRetainsMissingCheckpointEvidence` shows the first detectable gap and its missing range. |

## Show the API result

Use [part 6 of the proposed Stage 4 runbook](https://github.com/Oct8Hacker/financial-ledger-api/blob/68ec8b50df278f8511ade425a91f1fd18f852f16/docs/demo/stage-4-demo.md#6-fr-5-reconciliation) for the live healthy and unauthorized requests once the runbook merges. Stop that demo ledger using the [runbook cleanup](https://github.com/Oct8Hacker/financial-ledger-api/blob/68ec8b50df278f8511ade425a91f1fd18f852f16/docs/demo/stage-4-demo.md#cleanup-and-recovery) before running the standalone scenarios. The standalone runner starts a separate API and database.

Prepare a packaged jar in advance with JDK 21 or newer. On Windows PowerShell, use `./mvnw.cmd` for the package command.

```sh
./mvnw -B -DskipTests package
python scripts/verify_stage3.py target/financial-ledger-api-0.0.1-SNAPSHOT.jar --suite e2e
```

The runner creates its own PostgreSQL database, API process, keys, and genesis checkpoint. Use E2E-05 to show the healthy response, the discrepancy, and the incomplete scan on the separate ledger. [Recorded E2E results](testing/e2e-results.md)

| Condition | Expected outcome |
|---|---|
| Healthy postings | HTTP `200`, `status: ok`, all four checks `pass`. |
| Completed scan with a discrepancy | HTTP `200`, `status: mismatch`, with the failed check and supporting details. |
| Checkpoint storage prevents verification | HTTP `503` Problem Details. |
| Missing or wrong admin key | HTTP `401`, before opening a scan. |

Read the four checks by name: `currency_totals` compares debits and credits by currency, `wallet_balances` recomputes stored wallet balances, `transaction_balance` checks each debit/credit pair, and `hash_chain` verifies the posting sequence and checkpoint evidence. The endpoint reports findings without modifying ledger data. [Response reference](reconciliation.md)

## Brain query

**Question:** Why can reconciliation fail when the balances agree?

The balances and transaction pairs can still agree when the sequence or integrity evidence is broken. The chain uses keyed entry hashes and previous-entry links. A retained checkpoint independently records a verified tip, so reconciliation can identify missing checkpointed entries even when the arithmetic still balances. See the [ledger-hash-chain note](../brain/resources/ledger-hash-chain.md) and the [accepted ADR](adr/ADR-004-tamper-evidence.md).

## References

- [Ledger-hash-chain brain note](../brain/resources/ledger-hash-chain.md)
- [Traceability matrix](traceability-matrix.md), W5 and W6 rows
- [Checkpoint operations](checkpoints.md), including independent storage permissions
- [Stage 4 review record](../brain/projects/stage-4-review.md)
