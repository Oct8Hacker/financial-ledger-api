---
title: Brain Index
type: meta
author: Oct8Hacker
created: 2026-10-29
updated: 2026-11-30
tags: [index]
requirements: []
sources: []
status: draft
---

# 🧠 Financial Ledger – Second Brain

Start here. This vault holds everything the team learns and decides while building the **Financial Ledger & Digital Wallet API**. The rules for notes are in [`AGENTS.md`](../AGENTS.md) §4.

## How this vault works

| Folder | What goes here |
|---|---|
| `inbox/` | New notes. Everything lands here first via `brain-ingest`. |
| `projects/` | Active work with a deadline (one note per stage) |
| `areas/` | Ongoing responsibilities (code review, CI health, …) |
| `resources/` | Reference knowledge (concepts, research summaries) |
| `archive/` | Finished or inactive notes |
| `templates/` | Templates for new notes |

Run history is in [[log]].

## Active projects
- [[stage-1-requirements]]: SRS, brain setup, 10+ research notes, AGENTS.md, repo and CI skeleton

## Areas
_None yet._

## Resources

### Project brief
- [[financial-ledger-project-requirements]]: summary of the project PDF: FR-1 to FR-5, TQ-1 to TQ-6, the `simulate-transfer` skill and the gaps the SRS must close
- [[sdlc-workflow-requirements]]: summary of the SDLC PDF: SB-1 to SB-6, SE-1 to SE-7 and the shared testing rules

### Process & tools
- [[second-brain-learning-path]]: how to learn PARA, Obsidian, the AI-maintained brain and Agent Skills
- [[para-second-brain]]: PARA, CODE and linking applied to this vault and its brain skills

### Domain (finance & ledger)
- [[double-entry-bookkeeping]]: wallets as liabilities, balanced postings and the per-currency funding account (FR-1)
- [[representing-money]]: integer minor units, ISO 4217 currencies and rejecting cross-currency transfers (FR-1, TQ-6)
- [[immutable-ledger-reversals]]: append-only entries, full reversals linked to the original, and the insufficient-funds policy (FR-4)
- [[reconciliation]]: checking debits = credits per currency and stored balances = ledger sums on one snapshot (FR-5)
- [[ledger-hash-chain]]: HMAC hash chain, checkpoints and verification for tamper evidence (FR-4, FR-5)

### Data & concurrency
- [[acid-transactions]]: what atomicity, consistency, isolation and durability mean for a transfer (FR-1, FR-3)
- [[isolation-levels]]: concurrency anomalies, the lost update, and Read Committed vs Serializable (FR-3)
- [[database-locking]]: `SELECT ... FOR UPDATE` in wallet-ID order, deadlocks and timeouts (FR-3)
- [[sqlite-vs-postgresql]]: comparison of the two databases for concurrent writes, CI and permissions (stack ADR input)
- [[spring-boot-for-the-ledger]]: Spring transactions, migrations and validation choices for ADR-001

### API
- [[idempotency-keys]]: the `Idempotency-Key` header, fingerprints, 24-hour keys and the permanent `reference_id` (FR-2)
- [[rest-api-design]]: resource URLs, HTTP status codes, RFC 9457 problem details and OpenAPI (SE-7)
- [[input-validation-security]]: OWASP API risks, server-side validation, mass assignment and the admin key (TQ-4)

### Testing & CI
- [[testing-pyramid]]: test levels and example ledger checks for FR-1 to FR-5 (TQ-1 to TQ-6)
- [[concurrency-testing]]: making transfers truly overlap and injecting failures for rollback tests (FR-3, TQ-2)
- [[github-actions-ci]]: workflow triggers, jobs and a PostgreSQL service container for an isolated test database (TQ-5)

### Software engineering
- [[srs-writing]]: writing verifiable functional and non-functional requirements (SE-1)
- [[architecture-decision-records]]: ADR structure, lifecycle and a proposed Nygard template (SE-3)
- [[requirements-traceability-matrix]]: linking requirements to design, code and tests (SE-5)

## Stage reviews
- [[stage-4-review]]: final demonstration rehearsal, FR-5 walkthrough, and remaining release evidence
- [[stage-3-review]]: testing and CI evidence, defects, and the remaining v0.3 checklist
- [[stage-2-review]]: design decisions, evaluation evidence and submission follow-ups
- [[stage-1-review]]: retrospective with SRS integration resolved by PR #35 and remaining team review items.

## AI sessions
- [[ai-session-2026-11-29-stage-3-evaluations]]: Stage 3 query, ingestion and refinement evidence
- [[ai-session-2026-11-27-stage-2-review]]: Stage 2 review and brain workflow rerun
- [[ai-session-2026-11-25-p4-design]]: P4 ADR and design drafting, corrections and evaluation evidence.

## Archive
_Notes moved to `archive/` are listed here by `brain-refine`._
