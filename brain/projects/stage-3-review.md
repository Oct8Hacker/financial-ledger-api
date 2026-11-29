---
title: Stage 3 testing and CI review
type: stage-review
author: OmAghera
created: "2026-11-29"
updated: "2026-11-29"
tags: [stage-review, testing, ci]
requirements: [SB-2, SB-5, SE-5, TQ-3, TQ-5, TQ-7, TQ-8, SK-1, SK-2, NFR-1, NFR-2, NFR-3]
sources: ["docs/testing/test-plan.md", "docs/testing/defect-log.md", "docs/testing/load-test-evidence.md", "docs/testing/skill-evaluations.md", "PR #53", "PR #55", "PR #56", "PR #57", "PR #59", "PR #60", "PR #61 review"]
status: draft
---

# Stage 3 testing and CI review

This draft follows the Stage 3 criteria in [[sdlc-workflow-requirements]] and records implementation and test evidence through main commit `00be3e8`. See the [closeout checklist](#before-closing-stage-3) for evidence still due.

## What worked

- The team agreed on the posting-service interface before integration. W1 through W7 are represented on main, including the schema, user and wallet operations, idempotency, atomic posting, the hash chain, reconciliation, and the HTTP write routes for deposits, transfers, and reversals. The posted transfer can now be retried with the same key through the wired API. [Posting-service interface](../../docs/design/posting-service-interface.md) · [W3](https://github.com/Oct8Hacker/financial-ledger-api/pull/55) · [W7 write routes](https://github.com/Oct8Hacker/financial-ledger-api/pull/53)
- CI builds and tests against disposable PostgreSQL and publishes Maven and pytest XML reports. The Stage 3 test plan connects requirements to checks and identifies where packaged-API evidence is still due. [Test plan and CI PR](https://github.com/Oct8Hacker/financial-ledger-api/pull/59) · [CI on main](https://github.com/Oct8Hacker/financial-ledger-api/actions/runs/46281408386)
- The NFR-3 benchmark ran on three contributors’ machines. Across four runs, all 24 responses passed the four reconciliation checks with 100,000 ledger entries. The slowest response was 2.094 seconds against a five-second target. [Load-test evidence](../../docs/testing/load-test-evidence.md#nfr-3-reconciliation-latency)
- Transfer reads by ID and `reference_id` merged in #60. The packaged API at `781ffef` passed creation, same-key replay, both lookups, and reversal. The wallet balances and all four reconciliation checks matched before and after reversal. The follow-up fixed the `405` Problem Details `type` and cache header while preserving `Allow`. CI on the merge commit passed 265 Java tests, including all 15 transfer-read cases. [PR #60](https://github.com/Oct8Hacker/financial-ledger-api/pull/60) · [Re-review](https://github.com/Oct8Hacker/financial-ledger-api/pull/60#pullrequestreview-6103584612) · [Merge CI](https://github.com/Oct8Hacker/financial-ledger-api/actions/runs/46281408386)

## What did not work

- W3 initially released the claim for an ambiguous commit outcome. The merged fix distinguishes a known rollback from an uncertain outcome. Its regressions keep the claim for SQLState `40003` and verify that a successful commit with a lost acknowledgement replays the recorded response without moving balances or advancing the chain again. [W3 fix and evidence](https://github.com/Oct8Hacker/financial-ledger-api/pull/55) · [Defect log](../../docs/testing/defect-log.md)
- The first reconciliation step could report a mismatch as passing under temporary keys. Review also found unsafe inherited curl settings and checkpoint initialization in custom directories. The merged update keeps requests on loopback, preserves configured checkpoint archives, and returns failure for structural breaks even with temporary keys. [Local-check fixes and evaluations](https://github.com/Oct8Hacker/financial-ledger-api/pull/57)
- The first W7 deposit and transfer responses missed `Cache-Control: no-store` and the `code` used by W2 problems. The W7 review led to fixes for both. [W7 review fixes](https://github.com/Oct8Hacker/financial-ledger-api/commit/8e3685ce101902728681ea24c0bc28172fb74660)
- W2 review exposed a gap in rollback coverage. `WalletCreationRollbackIntegrationTest` now verifies that a failed wallet insert also rolls back the account insert. [W2 review fix](https://github.com/Oct8Hacker/financial-ledger-api/commit/2b9b9557b7e879a5bcd215a2d9d3e2e2d1b7c27c)
- The Stage 2 handoff left the Stage 3 deadline open, and Oct8Hacker reported that the team set it on the final day. The HTTP routes have merged. The end-to-end, load, and product-skill results still need to be linked. The repository track table still lists the owner fields as unassigned. [Closeout feedback](https://github.com/Oct8Hacker/financial-ledger-api/pull/61#pullrequestreview-6103422408) · [Track table](../../AGENTS.md#5-team)

## What we will change next stage

- Agree on the Stage 4 deadline and record the track owners at the start. Assign owners for the demo and its evidence before scheduling the rehearsal.
- Use one fresh, packaged-API demo run for wallet creation, funding, transfer replay, concurrent debits, reversal, and reconciliation. Keep the run and requirement links together so another team member can reproduce the results. [System-test cases](../../docs/testing/test-plan.md#system-tests-for-tq-3)
- Prepare the Stage 4 walkthrough with a live product flow, `local-check`, a brain query, and a requirement traced from a note through an ADR, its implementation, and a test. The workflow criteria are in [[sdlc-workflow-requirements]].

## Skill evaluation results (TQ-7)

| Skill | Result | Evidence |
|---|---|---|
| `local-check` | On 29 November 2026, the Windows and Git Bash run on `f7f4f6d` passed all five checks with JDK 25 and disposable PostgreSQL 18. All 250 Java tests passed, and both read-only endpoints reported healthy results. The merged evaluation records the targeted regressions. | [Recorded Stage 3 cases](../../docs/testing/skill-evaluations.md#stage-3-update-pr-57-second-review) |
| `simulate-transfer` | Stage 3 evaluation pending. | [Scenarios and expected outcomes](../../docs/testing/test-plan.md#stage-3-workloads-and-skill-evaluation) |
| Brain workflows | The Stage 3 query, ingest and refine cases passed. | [Stage 3 brain-workflow results](../../docs/testing/skill-evaluations.md#stage-3-brain-workflow-rerun-2026-11-29) · [[ai-session-2026-11-29-stage-3-evaluations]] |

## Before closing Stage 3

- [x] Record the transfer-read merge and its CI evidence. [PR #60](https://github.com/Oct8Hacker/financial-ledger-api/pull/60)
- [ ] Link the packaged-API results for E2E-01 through E2E-05, including the complete posting-to-reconciliation flow.
- [ ] Link the NFR-1 latency and NFR-2 concurrent-transfer results. Record the claim-to-completion timings and any takeovers against the 30-second lease (TBD-12).
- [ ] Link the recorded `simulate-transfer` run and its evaluation results.
- [ ] Confirm defect-log and traceability updates, including the merged W3 recovery regression for DEF-03 and the inherited curl proxy and trace defect for DEF-04. Use L23 as the regression evidence for DEF-04. [Local-check review cases](../../docs/testing/skill-evaluations.md#stage-3-update-pr-57-review-fixes)
- [ ] Refresh the changelog and get team review. Oct8Hacker can then tag `v0.3` at the reviewed commit.

## Links

- Previous stage handoff: [[stage-2-review]].
- Stage criteria and evidence obligations: [[sdlc-workflow-requirements]].
- Release summary: [changelog](../../CHANGELOG.md).
