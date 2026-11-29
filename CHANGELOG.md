# Changelog

## Unreleased (`v0.3`)

### Ledger and API

- Added the PostgreSQL ledger schema and restricted runtime role. Ledger entries are append-only and amounts use integer minor units. [#46](https://github.com/Oct8Hacker/financial-ledger-api/pull/46)
- Added user and wallet creation, wallet balances, and cursor-paginated wallet transaction history. [#56](https://github.com/Oct8Hacker/financial-ledger-api/pull/56)
- Added the posting service and HTTP endpoints for deposits, transfers, and admin reversals. A posting writes its two entries, balance updates, and ledger head in one transaction. [#55](https://github.com/Oct8Hacker/financial-ledger-api/pull/55) · [#53](https://github.com/Oct8Hacker/financial-ledger-api/pull/53)
- Added idempotency claims, leases, exact response replay, reference checks for posting, and hourly cleanup of expired keys. An unknown commit outcome returns `503` and retains the claim so the client can retry with the same key. [#51](https://github.com/Oct8Hacker/financial-ledger-api/pull/51) · [#55](https://github.com/Oct8Hacker/financial-ledger-api/pull/55) · [#53](https://github.com/Oct8Hacker/financial-ledger-api/pull/53)
- Added request validation and Problem Details for the money endpoints, including errors for invalid amounts, business rejections, and idempotency conflicts. [#53](https://github.com/Oct8Hacker/financial-ledger-api/pull/53)
- Added transfer reads by ID and `reference_id` with `reversal_id` when a reversal exists. Unsupported mutation methods return `405` with Problem Details and the `Allow` header. [#60](https://github.com/Oct8Hacker/financial-ledger-api/pull/60)

### Integrity and verification

- Added an HMAC hash chain and independent retained checkpoints. [#48](https://github.com/Oct8Hacker/financial-ledger-api/pull/48)
- Added admin reconciliation for currency totals, wallet balances, transaction pairs, and the hash chain on one read-only snapshot. The 100,000-entry benchmark recorded 24 successful scans across four runs, all under five seconds. [#50](https://github.com/Oct8Hacker/financial-ledger-api/pull/50) · [#54](https://github.com/Oct8Hacker/financial-ledger-api/pull/54) · [#58](https://github.com/Oct8Hacker/financial-ledger-api/pull/58) · [Benchmark evidence](docs/testing/load-test-evidence.md)
- Extended `local-check` with loopback-only health and reconciliation requests and a script-managed development checkpoint. It reports structural chain breaks as failures and a hash mismatch with temporary keys as inconclusive. [#57](https://github.com/Oct8Hacker/financial-ledger-api/pull/57)
- Added the Stage 3 test plan, defect log, and downloadable CI test reports for Maven and pytest. [#59](https://github.com/Oct8Hacker/financial-ledger-api/pull/59)

### Design documentation

- Aligned the design diagrams with the database schema, agreed how posting uses idempotency and the hash chain, and documented retry handling for unknown commits and retryable database errors. [#44](https://github.com/Oct8Hacker/financial-ledger-api/pull/44) · [#45](https://github.com/Oct8Hacker/financial-ledger-api/pull/45) · [#47](https://github.com/Oct8Hacker/financial-ledger-api/pull/47) · [#49](https://github.com/Oct8Hacker/financial-ledger-api/pull/49)
- Documented the W7 response contract for creation, reference replay, `Location`, and the reversal link. [#52](https://github.com/Oct8Hacker/financial-ledger-api/pull/52)

## v0.2-design

- Established the SRS and design baseline, including the reviewed architecture decisions and initial `local-check` workflow. [Stage 2 review](brain/projects/stage-2-review.md) · [v0.2-design tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.2-design)
