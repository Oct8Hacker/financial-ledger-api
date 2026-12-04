---
title: "AI-assisted work on the Financial Ledger project"
type: ai-session
author: Taneesh-Bhojawala
created: "2026-12-04"
updated: "2026-12-04"
tags: [ai-session]
requirements: [SB-6, SE-5, SK-2, TQ-3, TQ-5, TQ-7, NFR-1]
sources: ["PR #16", "PR #27", "PR #43", "PR #58", "PR #59", "PR #64", "PR #66"]
status: draft
---

# AI-assisted work on the Financial Ledger project

**Tool / model:** Codex  
**Goal:** Use Codex to support research, review requirements and pull requests, develop and verify tests, and prepare my part of the final demo.

## What worked

- **Research and requirements:** Summarised sources on the second brain, requirements and traceability, ADRs, testing, and CI. Connected the notes to ledger examples.
- **Design and verification:** Ran an independent `local-check` evaluation, verified the database isolation fix, and documented the results.
- **Implementation and testing:** Added the test plan and CI reports, reproduced the reconciliation benchmark, and ran the end-to-end and concurrent debit tests. All five end-to-end scenarios passed, and the debit tests produced the expected outcomes.
- **Demo preparation:** Rehearsed `local-check` and `brain-query` and shared the transfer-latency diagnostic for the Stage 4 review.

## What failed or needed correction

The first database isolation fix missed an environment-setting variant. The two NFR-1 load runs also missed the performance target. The follow-up observed waits at the shared chain-head lock, and the latency miss remains a known gap.

## What we changed after human review

Clarified which research examples were proposals, revised the ADR template, and extended the isolation fix to cover the missed case. Strengthened the deposit, pagination, and reconciliation assertions and reran all five end-to-end scenarios.

## Output

- [Requirements research](https://github.com/Oct8Hacker/financial-ledger-api/pull/16) and [ADR template](https://github.com/Oct8Hacker/financial-ledger-api/pull/27)
- [Local-check evaluation](https://github.com/Oct8Hacker/financial-ledger-api/pull/43), [reconciliation benchmark](https://github.com/Oct8Hacker/financial-ledger-api/pull/58), and [test plan and CI reports](https://github.com/Oct8Hacker/financial-ledger-api/pull/59)
- [End-to-end and load tests](https://github.com/Oct8Hacker/financial-ledger-api/pull/64) and [Stage 4 evidence](https://github.com/Oct8Hacker/financial-ledger-api/pull/66)

## Links

- Related: [[stage-3-review]], [[stage-4-review]]
