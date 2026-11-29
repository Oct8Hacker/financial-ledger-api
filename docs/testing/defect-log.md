# Defect log (TQ-8)

Record a significant defect when it is confirmed. Link the affected requirement and the report or PR, then add the regression test and a run that verifies the fix. Keep the entry in review until the fix and evidence are on `main`.

| ID | Stage and requirement | Confirmed behavior | Fix and regression evidence | Status |
|---|---|---|---|---|
| DEF-01 | Stage 2, SK-2, TQ-7 | Inherited Hikari and Maven settings could send the local check to a different database. | [PR #43](https://github.com/Oct8Hacker/financial-ledger-api/pull/43) clears the overrides. Cases L15 and L16 observed two decoy connections before the fix and zero afterward. [Evaluation evidence](skill-evaluations.md#independent-stage-2-evaluation) | Merged and verified |
| DEF-02 | Stage 2, SK-2, TQ-7 | A lowercase Spring datasource setting escaped the initial fix. | [PR #43](https://github.com/Oct8Hacker/financial-ledger-api/pull/43) handles alternate spellings. Case L17 observed zero decoy connections after the fix and all nine Java tests passed. [Evaluation evidence](skill-evaluations.md#independent-stage-2-evaluation) | Merged and verified |
| DEF-03 | Stage 3, FR-2.9–FR-2.10, FR-3.3 | The W3 review found that an uncertain COMMIT outcome could enter the confirmed-rollback path and release the idempotency claim. [Review finding](https://github.com/Oct8Hacker/financial-ledger-api/pull/55#discussion_r4730582108) | W3 needs a classifier regression for an explicit unknown outcome and recovery evidence that a same-key retry replays a committed response without a second posting. [Recovery test request](https://github.com/Oct8Hacker/financial-ledger-api/pull/55#discussion_r4730582110) | Open in W3 review |
