---
title: Stage 1 – Requirements
type: project
author: Oct8Hacker
created: 2026-10-29
updated: 2026-10-29
tags: [stage-1, deliverables]
requirements: [SE-1, SB-4]
sources: [SDLC_and_Workflow.pdf]
status: draft
---

# Stage 1 – Requirements

**Deadline:** _TBD_
**Owner:** P4 (with everyone contributing)

## Deliverables
- [ ] **SRS** with FR, NFR and SK requirements (`docs/srs.md`) – SE-1
- [ ] **Brain set up** as an Obsidian vault: PARA, [[index]], [[log]]
- [ ] **10+ research notes** added with `brain-ingest` (from every member – SB-6)
- [ ] **AGENTS.md** at repo root – SB-4
- [ ] **Repository + CI skeleton** (GitHub Actions running on every PR)

## Research notes plan (2–3 per member)

| Member | Notes |
|---|---|
| P1 | double-entry bookkeeping, ACID transactions, database locking and concurrency |
| P2 | idempotency keys, REST and HTTP status codes, input validation |
| P3 | testing pyramid, concurrency testing, CI with GitHub Actions |
| P4 | SRS writing, architecture decision records, PARA and the second brain |

## Open questions for the SRS
- [ ] Can a wallet ever go negative (overdraft)?
- [ ] One currency per wallet? Cross-currency transfers allowed or rejected?
- [ ] How does money first enter the system (deposit endpoint + system funding account)?
- [ ] Full or partial reversals? Who can reverse? Can a reversal be reversed?
- [ ] Do idempotency keys expire? Scoped per user/wallet?
- [ ] Is authentication in scope?
- [ ] What does reconciliation return on a mismatch?

## Links
- Learning material: [[second-brain-learning-path]]
- End-of-stage review: `stage-1-review` (write at the end – SB-2)
