---
title: Brain Log
type: meta
author: Oct8Hacker
created: 2026-10-29
updated: 2026-11-07
tags: [log]
requirements: []
sources: []
status: draft
---

# Brain Log

One line per brain-skill run or structural change, newest at the bottom.
Format: `- YYYY-MM-DD | skill/action | author (+ AI) | what was done | notes touched`

- 2026-10-29 | setup | Oct8Hacker (+ Claude) | Created vault skeleton, templates, index, brain skills | [[index]], [[stage-1-requirements]], [[second-brain-learning-path]]
- 2026-11-01 | brain-query | Taneesh-Bhojawala (+ Codex) | Collected existing reading resources for topic 18 (PARA, the second brain and agent skills; SB-1, SB-3, SB-6) and checked additional primary online sources | [[second-brain-learning-path]], [[stage-1-requirements]]
- 2026-11-01 | brain-ingest | OmAghera (+ Codex) | Ingested "Financial Accounting" | [[double-entry-bookkeeping]]
- 2026-11-02 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested Tiago Forte's PARA article for topic 18 using Taneesh's takeaways; separated project applications and retained unanswered questions (SB-1, SB-3, SB-6) | [[para-second-brain]]
- 2026-11-02 | brain-query + external verification | Taneesh-Bhojawala (+ Codex) | Explained SB-1, SB-3 and SB-6 in the topic 18 note; at the user's request, verified their origin against SDLC_and_Workflow.pdf outside the repository and vault; distinguished supporting requirements from proving completion | [[para-second-brain]]
- 2026-11-02 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Added the supplied SDLC PDF to resources and summarised its SB, SE, TQ-7 and TQ-8 requirements, team workflow and stage deliverables | [[sdlc-workflow-requirements]]
- 2026-11-02 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Added the supplied Financial Ledger project PDF to resources and summarised FR-1 to FR-5, TQ-1 to TQ-6 and simulate-transfer; separated required outcomes from design choices | [[financial-ledger-project-requirements]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Ingested "REST API Design: What is Idempotency?" (Reetesh Kumar, Medium) | [[idempotency-keys]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Added "Designing robust and predictable APIs with idempotency" (Stripe Blog) to existing note | [[idempotency-keys]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Added IETF draft "The Idempotency-Key HTTP Header Field" (draft-08) to existing note: fingerprint, 400/422/409 errors, security | [[idempotency-keys]]
- 2026-11-02 | review-fix | Oct8Hacker (+ Claude) | Addressed OmAghera review on #6: retry window and permanent reference_id, key scope, concurrent-duplicate behaviour, key validation vs unpredictability vs authorization, lost-response acceptance test | [[idempotency-keys]]
- 2026-11-02 | brain-ingest | OmAghera (+ Codex) | Ingested "Supported currencies" (Stripe) | [[representing-money]]
- 2026-11-02 | brain-ingest | OmAghera (+ Codex) | Ingested "Floating-Point Arithmetic: Issues and Limitations" (Python) | [[representing-money]]
- 2026-11-02 | brain-ingest | OmAghera (+ Codex) | Ingested "Global Financial Data Standards" (SIX) | [[representing-money]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Ingested "Best practices for REST API design" (John Au-Yeung, Stack Overflow Blog) | [[rest-api-design]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Added "HTTP response status codes" (MDN Web Docs) to existing note | [[rest-api-design]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Added RFC 9457 "Problem Details for HTTP APIs" to existing note: error body format, extensions, security | [[rest-api-design]]
- 2026-11-02 | brain-ingest | Oct8Hacker (+ Claude) | Added "OpenAPI Specification v3.2.1" to existing note: document structure, responses, security schemes (SE-7) | [[rest-api-design]]
- 2026-11-03 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested Tiago Forte's Building a Second Brain guide for topic 18 and applied CODE to a transfer-retry requirements example (SB-1, SB-6, SE-1, SE-5) | [[para-second-brain]]
- 2026-11-03 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested Obsidian's Internal links guide and recorded examples for linking notes, headings and requirement evidence (SB-1, SE-5) | [[para-second-brain]]
- 2026-11-03 | note-consolidation | Taneesh-Bhojawala (+ Codex) | Combined the PARA, CODE and Obsidian internal links drafts and redirected their log links (SB-1) | [[para-second-brain]]
- 2026-11-03 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "Agent Skills Overview" and recorded how the format and loading stages apply to repository workflows (SB-3) | [[para-second-brain]]
- 2026-11-03 | review-fix | OmAghera (+ Codex) | Addressed PR #7 feedback on currency exponents, ledger separation, SQLite storage and draft FR-1 rules | [[representing-money]]
- 2026-11-03 | brain-ingest | OmAghera (+ Codex) | Ingested "Correcting Transfers" | [[immutable-ledger-reversals]]
- 2026-11-03 | review-fix | OmAghera (+ Codex) | Documented and sourced database enforcement options for FR-4 in PR #9 | [[immutable-ledger-reversals]]
- 2026-11-03 | brain-ingest | coDEmaVEriCK06 (+ Claude) | Ingested topic 8 answers "Database locking & concurrency control" (SQLite, PostgreSQL and Python sqlite3 docs): BEGIN IMMEDIATE + WAL + busy_timeout, SELECT ... FOR UPDATE, pessimistic locking, deadlocks and retries | [[database-locking]]
- 2026-11-03 | update | coDEmaVEriCK06 (+ Claude) | Reframed topic 8 note around PostgreSQL (team decision): FOR UPDATE in ascending ID order as v1 design, Read Committed re-check (transaction-iso docs), 40P01 retry, opposite-direction deadlock test; SQLite moved to considered alternative | [[database-locking]]
- 2026-11-04 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "Agent Skills specification" and recorded frontmatter rules, instruction structure and script runtime considerations (SB-3) | [[para-second-brain]]
- 2026-11-04 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested the brain-ingest skill instructions and summarised source capture, draft updates and logging (SB-1, SB-3) | [[para-second-brain]]
- 2026-11-04 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested the brain-refine skill instructions and summarised PARA filing, duplicate merges and index maintenance (SB-1, SB-3) | [[para-second-brain]]
- 2026-11-04 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested the brain-query skill instructions and summarised evidence-based answers and document drafts (SB-3, SE-5) | [[para-second-brain]]
- 2026-11-04 | review-fix | coDEmaVEriCK06 (+ Claude) | Applied PR #12 review (Taneesh-Bhojawala): split server vs client retries, same-transaction idempotency record, narrowed lock-order claim, exact-balance and entry-pair test assertions, forced-race negative control, BEGIN IMMEDIATE journal modes, Python autocommit commit()/rollback() no-op (Python sqlite3 docs) | [[database-locking]], [[idempotency-keys]]
- 2026-11-04 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "Functional Requirements Examples and Templates" and applied testable requirement patterns to the ledger SRS (SE-1, SE-5) | [[srs-writing]]
- 2026-11-05 | brain-ingest | coDEmaVEriCK06 (+ Claude) | Ingested topic 6 answers "ACID transactions" (PostgreSQL transactions, WAL, WAL settings, constraints, CREATE TRIGGER docs; Wikipedia ACID): one transaction per money movement, crash-midway worked example, consistency split between constraints and service code, synchronous_commit/fsync defaults, failure-injection test idea | [[acid-transactions]]
- 2026-11-05 | review-fix | coDEmaVEriCK06 (+ Claude) | Fixed four unsupported claims from self-review: aborted-transaction wording (no PostgreSQL docs page states the error message or COMMIT-in-aborted behaviour, so dropped), WAL atomicity wording, fsync "never turn off" instead of default, cited transaction-iso for Read Committed never seeing uncommitted data | [[acid-transactions]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "Functional vs. Non-Functional Requirements" with EARS test setup, verification evidence and change-impact examples; distinguished concurrent-transfer correctness from proposed performance targets (SE-1, SE-5, FR-3) | [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "Characteristics of Effective Requirements and SRS" with ledger review examples for quality, TBDs, consistency and traceability (SE-1, SE-5) | [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "How to Write a System Requirements Specification" and proposed a ledger software SRS outline, interface examples and review workflow (SE-1, SE-3, SE-5, SE-7, SB-5) | [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested IEEE 830-1998 guidance on SRS structure, quality, input and data requirements, and resolving TBDs using an accessible university copy (SE-1, SE-5) | [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested the supplied ISO/IEC/IEEE 29148:2011 guidance on requirement attributes, verification, validation and SRS content; identified edition-specific references (SE-1, SE-5) | [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "What is a Traceability Matrix?" in a separate note linked to SRS research, with an illustrative FR-2 mapping, evidence distinctions and change-impact checks (SE-1, SE-5) | [[requirements-traceability-matrix]], [[srs-writing]]
- 2026-11-05 | brain-ingest | Taneesh-Bhojawala (+ Codex) | Ingested "How to Create and Use a Requirements Traceability Matrix" with proposed SE-5 columns, individual test results and reviewed maintenance responsibilities; clarified baselines and manual link updates (SE-5, SB-5, FR-3) | [[requirements-traceability-matrix]]
- 2026-11-06 | brain-ingest | coDEmaVEriCK06 (+ Claude) | Ingested topic 9 answers "SQLite vs PostgreSQL for a ledger" (SQLite, PostgreSQL and GitHub Docs): concurrent writes, constraints/triggers/permissions, local and CI setup (TQ-5), recommends PostgreSQL for v1 with professor's permission recorded, SQLite fallback behind storage interface | [[sqlite-vs-postgresql]]
- 2026-11-06 | review-fix | coDEmaVEriCK06 (+ Claude) | Fixed source-check findings in topic 9 note: SQLite deferrable FKs (foreignkeys.html §4.2), PostgreSQL deferrable UNIQUE/FK cited to sql-createtable.html, FK wording narrowed, constraint-trigger AFTER ROW limit, table-level locks, REVOKE needs non-owner app role, template no-other-sessions limit, CI service-container wording; removed link to unmerged acid-transactions note (now "see topic 6") | [[sqlite-vs-postgresql]]
- 2026-11-06 | brain-ingest | OmAghera (+ Codex) | Ingested TigerBeetle Financial Accounting into Topic 4 research: balanced postings and account types (FR-5) | [[reconciliation]]
- 2026-11-06 | brain-ingest | OmAghera (+ Codex) | Ingested Stripe Balance Summary into Topic 4 research: activity and currency-labelled reporting (FR-5) | [[reconciliation]]
- 2026-11-06 | brain-ingest | OmAghera (+ Codex) | Ingested PostgreSQL Transaction Isolation into Topic 4 research: consistent reconciliation snapshots (FR-3, FR-5) | [[reconciliation]]
- 2026-11-07 | review-fix | coDEmaVEriCK06 (+ Claude) | Applied PR #18 review (Taneesh-Bhojawala): TQ-2 test now fails after a balance update and before COMMIT; idempotency-key rollback split into lock-and-wait vs claim-first; crash example separates failure after first vs second write, with reconciliation catching both | [[acid-transactions]], [[idempotency-keys]]
- 2026-11-07 | review-fix | Taneesh-Bhojawala (+ Codex) | Addressed PR #13 feedback on the FR-2 example, open questions, review reference and Obsidian log links (SB-1, SB-5, SE-5) | [[para-second-brain]]
- 2026-11-07 | review-fix | coDEmaVEriCK06 (+ Claude) | Applied PR #20 review (Taneesh-Bhojawala): app role now lacks TRUNCATE as well as UPDATE and DELETE (separate privilege, skips ON DELETE triggers; sql-truncate.html), CI isolation via a fresh service container with schema applied, template cloning kept as an option and one-clone-per-job claim removed; replaced "see topic 6" with [[acid-transactions]] link now that PR #18 is merged | [[sqlite-vs-postgresql]], [[acid-transactions]]
- 2026-11-07 | review-fix | OmAghera (+ Codex) | Addressed PR #26 review on per-currency balance, source attribution and snapshot reads (FR-5) | [[reconciliation]]
- 2026-11-07 | review-fix | Taneesh-Bhojawala (+ Codex) | Addressed PR #16 feedback on the ISO catalogue citation, FR-2 retention proposal, planned-test wording, and source links (SE-1, SE-5, SB-5) | [[srs-writing]]
