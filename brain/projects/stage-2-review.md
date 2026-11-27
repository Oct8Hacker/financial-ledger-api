---
title: Stage 2 design review
type: stage-review
author: OmAghera
created: "2026-11-27"
updated: "2026-11-27"
tags: [stage-review]
requirements: [SB-2, SB-5, SE-2, SE-3, SK-2, TQ-7]
sources: ["docs/design.md", "docs/testing/skill-evaluations.md", "PR #41"]
status: draft
---

# Stage 2 design review

## What worked

- The team accepted the stack, concurrency, idempotency and tamper-evidence decisions together in #41. Reading ADR-002 through ADR-004 together settled the order for taking account locks, the chain-head lock and the final idempotency update.
- The [design document](../../docs/design.md) connects the architecture, ER diagram and posting sequence to the [SRS](../../docs/srs.md). The Spring Boot skeleton and database health check merged in #32. The initial local-check workflow and its evaluations merged in #39.

## What did not work

- L9 tested named database overrides. Its results alone cannot establish isolation for every Spring variable or Maven argument. Taneesh's follow-up must record the Hikari and Maven cases, decoy connection counts and the real 300-second timeout on the second machine (JDK 21).
- Moving the stack research note required updating six citations in ADR-001. Checking references by filename caught all six.

## What we will change next stage

- Before W3-W5, Aryan, Hrishabh and Om will agree how the posting transaction calls the idempotency and hash-chain code. Once W1 lands, Om will compare the schema with the ER and sequence diagrams. The team still needs to assign W2 and choose a Stage 3 deadline.
- Before tagging v0.2-design, link Taneesh's merged follow-up and its evaluation evidence here, confirm owner review of the diagrams, and merge the reviewed Stage 2 record. This draft is open for those updates.

## Skill evaluation results (TQ-7)

| Skill | Result | Evidence |
|---|---|---|
| brain-query | Drafted this review from the Stage 2 workflow criteria and checked deliverables against merged PRs. | [[sdlc-workflow-requirements]] and [evaluation sheet](../../docs/testing/skill-evaluations.md) |
| brain-ingest | Recorded the closeout session using the AI-session template. | [[ai-session-2026-11-27-stage-2-review]] |
| brain-refine | Filed the stack note in resources and the stage records in projects. | [[spring-boot-for-the-ledger]], [[index]], [[log]] |
| local-check | The first-machine cases are recorded. Second-machine evidence is pending integration. | #39 and the evaluation sheet |

## Links

- [[stage-1-review]] records the handoff into design.
- [[sdlc-workflow-requirements]] defines the stage deliverables and review requirement.
