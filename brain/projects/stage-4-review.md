---
title: Stage 4 review and demonstration
type: stage-review
author: OmAghera
created: "2026-11-30"
updated: "2026-11-30"
tags: [stage-review, demo, traceability]
requirements: [FR-5, SB-2, SB-3, SE-5, SK-1, SK-2, TQ-7, NFR-1]
sources: ["docs/fr-5-walkthrough.md", "docs/traceability-matrix.md", "docs/testing/load-test-evidence.md", "docs/testing/skill-evaluations.md", "PR #61", "PR #64", "PR #67", "PR #68", "v0.3 tag"]
status: draft
---

# Stage 4 review and demonstration

This draft records the rehearsal evidence and the remaining work for the final team demonstration. The live presentation and final release are still pending. [[sdlc-workflow-requirements]]

## What worked

- The tagged Stage 3 baseline includes the ledger API, the five passing packaged-API scenarios, the product-skill evaluation, and the Stage 3 review. [v0.3 tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.3) · [Stage 3 review](https://github.com/Oct8Hacker/financial-ledger-api/pull/61)
- The FR-5 walkthrough links the hash-chain note, ADR-004, W5 and W6, and the reconciliation integration tests. The ADR column also maps each work package to its design decision. [FR-5 walkthrough](../../docs/fr-5-walkthrough.md) · [Traceability matrix](../../docs/traceability-matrix.md)
- All five packaged-API rehearsal scenarios passed, including FR-5. The local Java suite passed all six `ReconciliationIntegrationTest` cases and all three controller cases. [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30)
- The [Stage 4 skill evidence](../../docs/testing/skill-evaluations.md) includes the Windows product-skill rerun merged in #67 and the local rehearsal recorded here. The [team runbook](../../docs/demo/stage-4-demo.md) covers FR-1 through FR-5 and the skills. The traceability walkthroughs cover FR-3 and FR-5, with an FR-2 outline in the runbook. [Runbook PR](https://github.com/Oct8Hacker/financial-ledger-api/pull/68)

## What did not work

- Taneesh-Bhojawala’s two NFR-1 workloads each completed 1,000 transfers with ten clients and passed reconciliation. The measured p95 values were 323.917 ms and 331.476 ms against the under-200 ms target. The `v0.3` tag records the miss as a known gap. [Load evidence](../../docs/testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads) · [v0.3 tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.3)
- The demo scripts needed three review rounds in [#68](https://github.com/Oct8Hacker/financial-ledger-api/pull/68) before OmAghera approved them:
  - isolation: inherited Spring and Flyway settings could redirect the API, teardown could stop or remove resources the demo did not create, and a remote Docker engine was accepted;
  - cleanup races: state was deleted when Docker could not answer, two starts could share one record, and a stop during startup could consume an incomplete record;
  - two Windows problems found while testing the fixes: the JVM inherited the caller's output handles, and setting an environment variable to `$null` in PowerShell leaves it as an empty string.

  The isolation rules already existed in `local-check` (DEF-01, DEF-02, DEF-04) but were not reused in the first version. The [runbook's isolation checks](../../docs/demo/stage-4-demo.md#isolation-checks) record the regression cases.
- On `v0.3`, Taneesh-Bhojawala’s 1,000-transfer diagnostic run reached 177.1998 ms p95. All 27 snapshots with active database work showed chain-head lock waits, with up to eight sessions waiting. The run met the target once. The lock’s contribution to the two recorded misses remains unmeasured. [Diagnostic evidence and original output](../../docs/testing/load-test-evidence.md#nfr-1-diagnostic-follow-up)

## What we will change after Stage 4

- Taneesh-Bhojawala owns the Stage 4 investigation. Compare chain-head lock wait and hold times with client p95 across repeated ten-client runs before deciding on a fix or a change to the SRS target. [Release follow-up](https://github.com/Oct8Hacker/financial-ledger-api/pull/65) · [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Keep the [traceability matrix](../../docs/traceability-matrix.md), walkthrough, and test-run links aligned when the code or acceptance criteria change.
- Start any new script that launches the API from `local-check`'s isolation rules: a local Docker engine only, an explicitly built environment, and cleanup limited to recorded resources.
- Demo follow-up agreed in #68: if `start-demo.ps1` itself is killed between `docker run` returning and the container ID being recorded, that container has no record. It has a unique `ledger-demo-` name and `--rm`, so it can be removed by hand. Recovering it automatically by label is left for later.

## Skill evaluation results (TQ-7)

| Skill or workflow | Result | Evidence |
|---|---|---|
| `local-check` | Five steps passed, including 265 Java tests and live health and reconciliation. | [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30) |
| `simulate-transfer` | Six steps passed, including exact replay, concurrent debits, and all four reconciliation checks. | [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30) |
| Brain query | Drafted an answer that traces balance checks and checkpoint verification to the source notes and ADR. | [FR-5 query and references](../../docs/fr-5-walkthrough.md#brain-query) · [[ledger-hash-chain]] |

## Before closing Stage 4

- [ ] Record the live outcomes in the table and capture team review.
- [ ] Link the standalone FR-2 walkthrough when it lands.
- [ ] Finalize the changelog and tag the final commit after team review.

### Live presentation record

Presenters follow the [running order](../../docs/demo/stage-4-demo.md#running-order). Use the result column for the live presentation.

| Segment | Planned presenter | Live result |
|---|---|---|
| FR-1 through FR-4 API demonstration | Oct8Hacker | Pending |
| FR-5 API demonstration and [FR-5 walkthrough](../../docs/fr-5-walkthrough.md) | OmAghera | Pending |
| `simulate-transfer` | coDEmaVEriCK06 | Pending |
| `local-check` and brain query | Taneesh-Bhojawala | Pending |
| [FR-3 walkthrough](../../docs/demo/fr-3-traceability.md) | Oct8Hacker | Pending |
| [FR-2 walkthrough outline](../../docs/demo/stage-4-demo.md#9-traceability-walkthroughs) | coDEmaVEriCK06 | Pending |

## Links

- Stage 3 handoff: [[stage-3-review]].
- Stage review criteria: [[sdlc-workflow-requirements]].
- Walkthrough context: [[ledger-hash-chain]].
- Release history: [changelog](../../CHANGELOG.md).
