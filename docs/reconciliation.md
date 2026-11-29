# Ledger reconciliation (W6, FR-5)

Call `GET /v1/reconciliation` with the `X-Admin-Key` header. Set `LEDGER_ADMIN_KEY` in the API process environment to the canonical padded Base64 encoding of at least 32 random bytes. Generate it independently of `LEDGER_HMAC_KEY`. The API rejects invalid configuration and refuses to start if both keys have the same decoded value. Missing, incorrect or repeated request keys return 401 without opening a scan. Reversal can use the same validator and header.

The API reads retained checkpoint records from `LEDGER_CHECKPOINT_DIR`, which defaults to `/var/lib/ledger-checkpoints/records`. Point it at the API's read-only view of the operator archive. For genesis initialization, permissions and scheduling, see [checkpoint operations](checkpoints.md).

**Local development.** On a laptop there is no operator archive. [local-check](../skills/local-check/SKILL.md) points `LEDGER_CHECKPOINT_DIR` at `.local/checkpoints` (gitignored) and writes the genesis record there the first time, so reconciliation returns 200 locally and in the Stage 4 demo. A folder you set yourself in `LEDGER_CHECKPOINT_DIR` is treated as an archive and never written. The chain then verifies from genesis to the head. To keep earlier local entries verifiable, set your own `LEDGER_HMAC_KEY` and `LEDGER_ADMIN_KEY` in `.env` (see `.env.example`); with throwaway keys, entries from earlier runs fail `hash_chain` with the reason `hash_mismatch`, which local-check reports as inconclusive rather than as a pass. A structural chain break (`sequence_gap`, `predecessor_mismatch`, `head_mismatch`, a checkpoint problem) and any balance or totals mismatch fail whatever the keys. A local folder is not tamper-evident storage: it is for development only.

A completed scan returns 200 with `status` set to `ok` or `mismatch` and `Cache-Control: no-store`. It includes `snapshot_time`, `latest_checkpoint_time`, `currency_totals`, `wallets_checked`, and a `checks` list with these names:

| Check | What it verifies | Failure details |
|---|---|---|
| `currency_totals` | Debits and credits agree for INR and USD separately, including funding accounts and reversal entries. | Currency, total debits, and total credits. |
| `wallet_balances` | Each wallet's stored balance equals its credits minus debits, including wallets with no entries. | Wallet ID, currency, stored balance, ledger balance, and stored minus ledger difference. |
| `transaction_balance` | Each transaction has one debit and one credit of equal amount in the transaction's currency. | Transaction ID. |
| `hash_chain` | Sequences, predecessor links, MACs, every captured anchor and the stored head agree. | First detectable break with a reason, sequence evidence and entry ID when available. |

Each check reports `result` (`pass` or `fail`), `failure_count` and up to 100 entries in `failures`. A hash-chain failure counts as one failed check. For a sequence gap, the detail gives the next surviving entry and the inclusive missing range. If the gap includes retained checkpoint entries, it also identifies the earliest missing checkpoint. Amounts are exact integers in minor units.

The API captures checkpoint files before opening a read-only Repeatable Read transaction. All four checks share that snapshot. If the database or checkpoint storage prevents completion, the response is 503 problem details. The endpoint reports its findings without repairing ledger data. See [ADR-004](adr/ADR-004-tamper-evidence.md) for detection limits.
