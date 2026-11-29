---
name: simulate-transfer
description: Demonstrate the Financial Ledger API on a disposable local ledger. Fund two wallets, post a transfer, verify exact same-key replay and a concurrent debit race, and reconcile the ledger. Use for the Stage 3 skill evaluation or when asked to simulate a transfer end to end.
compatibility: Requires Python 3.10 or newer, JDK 21 or newer and a local Docker engine (Docker Desktop on Windows).
---

# simulate-transfer

Exercise the live API and report evidence for SK-1.1–SK-1.6 and TQ-7.

## Inputs

- A packaged ledger API jar. The runner starts its own PostgreSQL 18 container and API on loopback, creates a temporary genesis checkpoint and generates throwaway keys. The admin key stays in memory and is sent only on the reconciliation request.

## Steps

Run from the repository root:

```sh
./mvnw -B -DskipTests package
python3 skills/simulate-transfer/scripts/simulate-transfer.py --jar target/financial-ledger-api-0.0.1-SNAPSHOT.jar
```

| Step | Pass criteria |
|---|---|
| Setup | Check health, create two users and one INR wallet per user, and read both zero balances. |
| Funding | Deposit 1,000 and 100 minor units through the API with fresh keys and references. Record both starting balances and verify each wallet has its deposit in history. |
| Transfer | POST a 300-unit transfer with a fresh key and reference. Require HTTP 201, balances 700 and 400, and one corresponding debit and credit in wallet history. |
| Replay | Resend the same payload with the same key. Compare status, raw response body bytes and `Location` (including presence). Require unchanged balances and exactly the same postings in both histories. |
| Concurrent debits | Release two 500-unit requests together, with distinct keys and references. Require one HTTP 201 and one HTTP 422 insufficient-funds problem. Verify balances of 200 and 900 and exactly one additional transfer in both histories. |
| Reconciliation | Require HTTP 200, status `ok` and passing currency totals, wallet balances, transaction balance and hash-chain checks. Report the final balances. |

The script prints PASS or FAIL for each attempted step and SKIP for dependent steps after a failure. Exit codes are 0 for success, 1 for a failed check and 2 for invalid inputs. Report HTTP statuses and posting evidence from the summary. On success or failure, the runner stops its API and removes its container, anonymous database volume and temporary checkpoint directory before reporting the overall result. Ledger rows remain append-only.

## Evaluation

Before each applicable stage submission, run the workflow above and record the environment, API revision, command and result for each step in [skill evaluations](../../docs/testing/skill-evaluations.md).

## References

- [SRS §6.1 and §7.1](../../docs/SRS_Final.pdf)
- [Stage 3 test plan](../../docs/testing/test-plan.md)
- [[financial-ledger-project-requirements]], [[idempotency-keys]], [[concurrency-testing]]
