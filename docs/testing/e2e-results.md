# Stage 3 end-to-end results (TQ-3)

All five scenarios in the [test plan](test-plan.md#system-tests-for-tq-3) passed against the packaged API at `fa1b756`, including the rerun with the strengthened deposit, pagination and reconciliation checks. The run used Windows 11 build 26300, Temurin JDK 21.0.12.1, Docker Engine 29.9.3, and PostgreSQL 18.7.

| Scenario | Observed result | Verdict |
|---|---|---|
| E2E-01 · FR-1 · Wallet and deposit | A new INR wallet started at zero. A 600-minor-unit deposit wrote one 600-unit funding debit and credited the requested wallet. A second deposit raised the balance to 1,000. Page one contained exactly the 400-unit deposit with a next cursor. Page two contained exactly the 600-unit deposit with no further cursor. Both matched their deposit transaction IDs. | Pass |
| E2E-02 · FR-2 · Idempotency and transfer lookup | A 300-unit transfer returned 201. A same-key retry returned the same 201 body bytes and Location. A new key with the same reference and payload returned 200 with the original transfer. Lookups by ID and reference agreed. The ledger gained two entries and the balances moved once to 700 and 400. | Pass |
| E2E-03 · FR-3, NFR-4 · Concurrent debits and restart | Two simultaneous 500-unit debits returned one 201 and one insufficient-funds 422. Exactly two entries were added. The final balances of 200 and 900 and the original transfer survived an API restart using the same database and keys. | Pass |
| E2E-04 · FR-4 · Reversal and immutability | A missing or wrong admin key returned 401. PUT, PATCH and DELETE returned 405 with all four Problem Details fields. A valid reversal returned 201 and a repeat returned 422. The original transfer linked to one reversal and its original fields were unchanged. Exactly two entries were added and balances became 500 and 600. | Pass |
| E2E-05 · FR-5 · Reconciliation | A missing admin key returned 401. A clean scan returned 200 `ok` and passed all four checks. A deliberately inconsistent wallet balance returned 200 `mismatch` and identified the wallet-balance check. A missing genesis checkpoint returned 503 as Problem Details with `type`, `title`, `status` and `detail`. After restoring the fixtures, reconciliation returned 200 `ok` again. Every call left the full contents of the ledger rows unchanged. | Pass |

## Reproduce

Build the application from the revision under test with JDK 21+ and use Python 3.11+ and local Docker.

```bash
./mvnw -B -DskipTests package
python scripts/verify_stage3.py target/financial-ledger-api-0.0.1-SNAPSHOT.jar --suite e2e
```

Use `./mvnw.cmd` instead of `./mvnw` in PowerShell. The [runner](../../scripts/verify_stage3.py) uses a temporary loopback database, API process, keys and checkpoint directory. It prints the five verdicts as JSON and cleans up its temporary resources after the run.
