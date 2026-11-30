# Changelog

## v1.0 (2026-11-30)

- Added the Stage 4 review and demonstration record. [Stage 4 review](brain/projects/stage-4-review.md) · [#66](https://github.com/Oct8Hacker/financial-ledger-api/pull/66)
- Added ADR links to the traceability matrix and the FR-5 walkthrough from the brain note through the hash chain, reconciliation, and integration tests. [Traceability matrix](docs/traceability-matrix.md) · [FR-5 walkthrough](docs/fr-5-walkthrough.md) · [#66](https://github.com/Oct8Hacker/financial-ledger-api/pull/66)
- Added the live demo runbook for FR-1 to FR-5, the skills and the walkthroughs, with start and stop scripts for a disposable demo ledger. The scripts accept only a local Docker engine, give the API an explicitly built environment, record what they create and remove only that, and lock the record during startup. Added the FR-3 walkthrough from the locking notes through ADR-002, the posting code and the concurrency tests. [Demo runbook](docs/demo/stage-4-demo.md) · [FR-3 walkthrough](docs/demo/fr-3-traceability.md) · [#68](https://github.com/Oct8Hacker/financial-ledger-api/pull/68)
- Recorded the Stage 4 skill evaluations, including the Windows `simulate-transfer` rerun. [Skill evaluations](docs/testing/skill-evaluations.md) · [#67](https://github.com/Oct8Hacker/financial-ledger-api/pull/67)
- Recorded the `v0.3` release date, the NFR-1 disposition and owner, and the lock diagnostic with its original output. [Load evidence](docs/testing/load-test-evidence.md#nfr-1-diagnostic-follow-up) · [#65](https://github.com/Oct8Hacker/financial-ledger-api/pull/65)

### Known gaps

- The live Stage 4 presentation results are recorded after this release, in the [Stage 4 review](brain/projects/stage-4-review.md#live-presentation-record). The application code is unchanged since `v0.3`; this release adds the Stage 4 records, walkthroughs and demo tooling.
- NFR-1 still misses its p95 target of under 200 ms in the recorded ten-client runs (323.917 ms and 331.476 ms). Taneesh-Bhojawala owns the investigation, starting with the shared chain-head lock. [Load evidence](docs/testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads)

## v0.3 (2026-11-30)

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
- Added the `simulate-transfer` workflow and recorded passing checks for wallet funding, transfer, same-key replay, concurrent debits, and reconciliation. [#62](https://github.com/Oct8Hacker/financial-ledger-api/pull/62) · [Skill results](docs/testing/skill-evaluations.md#simulate-transfer-stage-3-sk-11sk-16-tq-7)
- Recorded passing results for all five packaged-API scenarios and both NFR-2 load runs. Added the Stage 3 runner and published the transfer latency measurements. [#64](https://github.com/Oct8Hacker/financial-ledger-api/pull/64) · [End-to-end results](docs/testing/e2e-results.md) · [Load results](docs/testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads)
- Linked the Stage 3 test evidence to the requirements and recorded the verified fixes for DEF-03 and DEF-04. [#63](https://github.com/Oct8Hacker/financial-ledger-api/pull/63) · [Traceability matrix](docs/traceability-matrix.md)

### Design documentation

- Aligned the design diagrams with the database schema, agreed how posting uses idempotency and the hash chain, and documented retry handling for unknown commits and retryable database errors. [#44](https://github.com/Oct8Hacker/financial-ledger-api/pull/44) · [#45](https://github.com/Oct8Hacker/financial-ledger-api/pull/45) · [#47](https://github.com/Oct8Hacker/financial-ledger-api/pull/47) · [#49](https://github.com/Oct8Hacker/financial-ledger-api/pull/49)
- Documented the W7 response contract for creation, reference replay, `Location`, and the reversal link. [#52](https://github.com/Oct8Hacker/financial-ledger-api/pull/52)

### Known performance gap

- NFR-1 missed its p95 target of under 200 ms in both 10-client transfer runs. The measured p95 was 323.917 ms and 331.476 ms. [Load results](docs/testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads)

## v0.2-design

- Established the SRS and design baseline, including the reviewed architecture decisions and initial `local-check` workflow. [Stage 2 review](brain/projects/stage-2-review.md) · [v0.2-design tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.2-design)
