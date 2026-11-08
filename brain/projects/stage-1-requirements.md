---
title: Stage 1 – Requirements
type: project
author: Oct8Hacker
created: 2026-10-29
updated: 2026-11-08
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
- [x] **Brain set up** as an Obsidian vault: PARA, [[index]], [[log]]
- [x] **10+ research notes** added with `brain-ingest` (from every member – SB-6): 21 notes, sorted into `resources/` on 2026-11-08
- [x] **AGENTS.md** at repo root – SB-4
- [x] **Repository + CI skeleton** (GitHub Actions running on every PR)

## Research notes plan (2–3 per member)

| Member | Notes |
|---|---|
| P1 | double-entry bookkeeping, ACID transactions, database locking and concurrency |
| P2 | idempotency keys, REST and HTTP status codes, input validation |
| P3 | testing pyramid, concurrency testing, CI with GitHub Actions |
| P4 | SRS writing, architecture decision records, PARA and the second brain |

## Open questions for the SRS
Answered on 2026-11-08. The full list of decisions, with reasons, goes in the SRS's **Decisions and assumptions** section; the team's review of the SRS PR is the agreement (SB-5).

- [x] Can a wallet ever go negative (overdraft)? **No.** Customer wallets never go below zero; only the system funding accounts can.
- [x] One currency per wallet? Cross-currency transfers allowed or rejected? **One fixed currency per wallet (INR and USD).** Cross-currency transfers are rejected with 422; conversion is out of scope ([[representing-money]]).
- [x] How does money first enter the system? **Any caller can make a simulated deposit into any wallet.** It debits the funding account for that currency and credits the wallet in one balanced transaction ([[double-entry-bookkeeping]]).
- [x] Full or partial reversals? Who can reverse? Can a reversal be reversed? **Full only, admin only, at most once; a reversal cannot be reversed** ([[immutable-ledger-reversals]]).
- [x] Do idempotency keys expire? Scoped per user/wallet? **24 hours, globally unique**, plus a permanent `reference_id` on transfers and deposits ([[idempotency-keys]]).
- [x] Is authentication in scope? **Only one admin API key** for reversals, reconciliation and chain verification, documented as a known limitation ([[input-validation-security]]).
- [x] What does reconciliation return on a mismatch? **200 with `status: mismatch`** and the affected currencies and wallets; no automatic repair ([[reconciliation]]).

Further questions raised by the research notes, also answered on 2026-11-08:

- [x] How are amounts sent in JSON? **As integers in minor units** (e.g. `10050` for ₹100.50), with a maximum of 100,000,000 per request. Zero, negative, decimal and string amounts are rejected with 422 ([[representing-money]], [[input-validation-security]]).
- [x] Which status code means insufficient funds? **422** with an RFC 9457 problem type. **409** is kept only for an idempotency key that is still in progress ([[rest-api-design]]).
- [x] What does a duplicate request get while the first is still running? **409, using the claim-first design.** The server commits the key as `in_progress` before posting the transfer, so a duplicate with the same key gets 409 at once and retries later with the same key, unchanged. Exactly one transfer posts; once the first finishes, a retry gets the stored response. This follows the IETF draft's 409 for a request still being processed. Tests expect one 201 and one 409. The idempotency ADR decides only how it is built: the claim row, recovering a key stuck `in_progress` after a crash, and the timeout ([[idempotency-keys]]).
- [x] What are the `reference_id` rules? **Required on transfers and deposits.** Same `reference_id` with the same payload returns **200** with the original transfer; with a different payload, **422** ([[idempotency-keys]]).
- [x] How are lists paginated? **Cursor-based**, `?limit=50&cursor=…`, with a maximum of 100 ([[rest-api-design]]).
- [x] What performance targets go in the SRS? **Expected targets, not promises**, each with how it is measured ([[srs-writing]]).

Design-level questions (stack, isolation level, locking, hash-chain layout) are left to ADRs after the SRS.

## Links
- Learning material: [[second-brain-learning-path]]
- End-of-stage review: `stage-1-review` (write at the end – SB-2)
