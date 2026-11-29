---
title: "Evaluating the Stage 3 brain workflows"
type: ai-session
author: OmAghera
created: "2026-11-29"
updated: "2026-11-29"
tags: [ai-session, stage-review]
requirements: [FR-2, FR-4, SB-1, SB-2, TQ-7]
sources: ["Stage 3 closeout and evaluation session with Codex, 2026-11-29", "PR #61"]
status: draft
---

# Evaluating the Stage 3 brain workflows

**Tool / model:** Codex

**Goal:** Draft the Stage 3 review from the team's notes and verify that the vault can capture, file, and retrieve the evaluation evidence.

## What worked

- The Stage 3 review links the workflow criteria to the merged PRs, CI, and the reconciliation benchmark. The workflow note links back to the review.
- The evaluation used the AI session template and linked the new note to the review. The note could move from inbox to projects under the same filename.

## What failed or needed correction

- The 100,000-entry reconciliation benchmark measures NFR-3. It does not establish transfer latency, concurrent posting safety at the planned load, or the adequacy of the 30-second lease. The review leaves those results pending.

## What we changed after human review

- This session note and the closeout draft are open for human review in #61.

## Output

- [[stage-3-review]] and the [Stage 3 evaluation results](../../docs/testing/skill-evaluations.md#stage-3-brain-workflow-rerun-2026-11-29).

### Query evaluation

**Question:** How should a client find an earlier transfer after its idempotency key expires, and how does the ledger represent a reversal?

Use the permanent `reference_id` to look up the transfer before retrying with a new key. While the original key is retained, a matching request can replay the stored response. [[idempotency-keys]]

A full reversal is a separate balanced posting for the same amount and currency with the directions swapped. It links to the original transfer, whose entries stay unchanged. [[immutable-ledger-reversals]]

**Notes used**

- [[idempotency-keys]]
- [[immutable-ledger-reversals]]

## Links

- [[stage-3-review]]
- [[sdlc-workflow-requirements]]
