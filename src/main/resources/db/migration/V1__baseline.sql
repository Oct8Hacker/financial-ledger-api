-- Baseline migration for the skeleton app.
-- It creates no tables: the ledger schema (accounts, transactions, ledger entries,
-- idempotency records, chain head and checkpoints) is added by later migrations
-- once ADR-002, ADR-003 and ADR-004 are accepted.
SELECT 1;
