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
- Aryan (Oct8Hacker) owned ADR-001 (technology stack, #31) and ADR-002 (concurrency, #37, aligned in #40). Hrishabh (coDEmaVEriCK06) owned ADR-003 (idempotency, #34, aligned with ADR-002 in #38). Om (OmAghera) owned ADR-004 (tamper evidence) and the design diagrams in #33. The final SRS landed on main in #35, and Om updated the design and ADR-004 references to the merged ADR-003 in #36.
- Searching by filename found all six ADR-001 citations when the Spring Boot note moved.
- The [design document](../../docs/design.md) connects the architecture, ER diagram and posting sequence to the [SRS](../../docs/srs.md). The Spring Boot skeleton and database health check merged in #32. The initial local-check workflow and its evaluations merged in #39.

## What did not work

- L9 tested named database overrides. Its results alone cannot establish isolation for every Spring variable or Maven argument. In [PR #43](https://github.com/Oct8Hacker/financial-ledger-api/pull/43), Taneesh reports zero decoy connections for both the Hikari URL and Maven argument cases after the fix. His second-machine run used JDK 21 and exercised the 300-second build timeout.

## What we will change next stage

- Aryan (W3, posting service), Hrishabh (W4, idempotency layer) and Om (W5, hash chain and checkpoints) will agree on the posting transaction interface before implementing those components. Once W1 (database schema) lands, Om will compare it with the ER and sequence diagrams. The team still needs to assign W2 (user and wallet endpoints) and choose a Stage 3 deadline.
- In the TBD-12 load test, measure lock waits and end-to-end posting times under contention with ADR-002's timeout settings. Compare observed posting times with ADR-003's 30-second idempotency lease to check whether a healthy request can still be running when its lease expires. The timeout settings alone do not bound a whole request.
- Before tagging v0.2-design, confirm #43 and its evaluation evidence have merged, confirm owner review of the diagrams, and merge the reviewed Stage 2 record. This draft is open for those updates.

## Skill evaluation results (TQ-7)

| Skill | Result | Evidence |
|---|---|---|
| brain-query | Drafted this review from the Stage 2 workflow criteria and checked deliverables against merged PRs. | [[sdlc-workflow-requirements]] and [evaluation sheet](../../docs/testing/skill-evaluations.md) |
| brain-ingest | Recorded the closeout session using the AI-session template. | [[ai-session-2026-11-27-stage-2-review]] |
| brain-refine | Filed the stack note in resources and the stage records in projects. | [[spring-boot-for-the-ledger]], [[index]], [[log]] |
| local-check | The first-machine cases are recorded. Second-machine evidence is pending integration. | #39, #43 and the evaluation sheet |

## Links

- [[stage-1-review]] records the handoff into design.
- [[sdlc-workflow-requirements]] defines the stage deliverables and review requirement.
