---
title: Stage 4 review and demonstration
type: stage-review
author: OmAghera
created: "2026-11-30"
updated: "2026-11-30"
tags: [stage-review, demo, traceability]
requirements: [FR-5, SB-2, SB-3, SE-5, SK-1, SK-2, TQ-7, NFR-1]
sources: ["docs/fr-5-walkthrough.md", "docs/traceability-matrix.md", "docs/testing/load-test-evidence.md", "docs/testing/skill-evaluations.md", "PR #61", "PR #64", "v0.3 tag"]
status: draft
---

# Stage 4 review and demonstration

This draft records the rehearsal evidence and the remaining work for the final team demonstration. The live presentation and final release are still pending. [[sdlc-workflow-requirements]]

## What worked

- The tagged Stage 3 baseline includes the ledger API, the five passing packaged-API scenarios, the product-skill evaluation, and the Stage 3 review. [v0.3 tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.3) · [Stage 3 review](https://github.com/Oct8Hacker/financial-ledger-api/pull/61)
- The FR-5 walkthrough links the hash-chain note, ADR-004, W5 and W6, and the reconciliation integration tests. The ADR column also maps each work package to its design decision. [FR-5 walkthrough](../../docs/fr-5-walkthrough.md) · [Traceability matrix](../../docs/traceability-matrix.md)
- All five packaged-API rehearsal scenarios passed, including FR-5. The local Java suite passed all six `ReconciliationIntegrationTest` cases and all three controller cases. [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30)

## What did not work

- Taneesh-Bhojawala’s two NFR-1 workloads each completed 1,000 transfers with ten clients and passed reconciliation. The measured p95 values were 323.917 ms and 331.476 ms against the under-200 ms target. The `v0.3` tag records the miss as a known gap. [Load evidence](../../docs/testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads) · [v0.3 tag](https://github.com/Oct8Hacker/financial-ledger-api/tree/v0.3)
- Taneesh-Bhojawala’s separate diagnostic run came in at 177 ms p95. Transfers were waiting for the chain-head lock in all 27 samples with active database work, with up to eight waiting at once. This identifies a likely source of queueing. The time it added to the two earlier load runs remains unmeasured. [Diagnostic evidence](../../docs/testing/load-test-evidence.md#nfr-1-diagnostic-follow-up)

## What we will change after Stage 4

- Taneesh-Bhojawala owns the Stage 4 investigation. Compare chain-head lock wait and hold times with client p95 across repeated ten-client runs before deciding on a fix or a change to the SRS target. [Release follow-up](https://github.com/Oct8Hacker/financial-ledger-api/pull/65) · [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Keep the [traceability matrix](../../docs/traceability-matrix.md), walkthrough, and test-run links aligned when the code or acceptance criteria change.

## Skill evaluation results (TQ-7)

| Skill or workflow | Result | Evidence |
|---|---|---|
| `local-check` | Five steps passed, including 265 Java tests and live health and reconciliation. | [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30) |
| `simulate-transfer` | Six steps passed, including exact replay, concurrent debits, and all four reconciliation checks. | [Stage 4 rehearsal](../../docs/testing/skill-evaluations.md#stage-4-rehearsal-2026-11-30) |
| Brain query | Drafted an answer that traces balance checks and checkpoint verification to the source notes and ADR. | [FR-5 query and references](../../docs/fr-5-walkthrough.md#brain-query) · [[ledger-hash-chain]] |

## Before closing Stage 4

- [ ] Record the live presentation and team review, including the product workflow, reconciliation, `local-check`, the brain query, and the requirement trace.
- [ ] Finalize the changelog and tag the final commit after team review.

## Links

- Stage 3 handoff: [[stage-3-review]].
- Stage review criteria: [[sdlc-workflow-requirements]].
- Walkthrough context: [[ledger-hash-chain]].
- Release history: [changelog](../../CHANGELOG.md).
