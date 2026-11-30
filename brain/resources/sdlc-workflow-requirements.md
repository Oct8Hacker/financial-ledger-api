---
title: SDLC Workflow and Second Brain Requirements
type: research
author: Taneesh-Bhojawala
created: 2026-11-02
updated: 2026-11-30
tags: [assignment, sdlc, second-brain, requirements, source-summary]
requirements: [SB-1, SB-2, SB-3, SB-4, SB-5, SB-6, SE-1, SE-2, SE-3, SE-4, SE-5, SE-6, SE-7, TQ-7, TQ-8]
sources: [brain/resources/SDLC_and_Workflow.pdf]
status: draft
---

# SDLC Workflow and Second Brain Requirements

**Summary:** The SDLC assignment defines the shared process, documentation, brain, skills, collaboration and testing obligations for the course projects. This note is a source summary; the linked PDF remains authoritative, and this draft does not prove any deliverable is complete.

## Key points
- Maintain a PARA vault with an inbox, an index and a run log; use `brain-ingest`, `brain-refine` and `brain-query` to maintain and use the knowledge.
- SB-1 to SB-6 cover connections between notes, stage reviews, citations, root agent instructions, PR review and visible contributions from every member.
- SE-1 to SE-7 require requirements and design documentation, recorded decisions, a development plan, traceability, provider interfaces and user/API documentation.
- `local-check` must build, test, start the server, call a read-only fetch endpoint and report a result for each step.
- CI must cover build, lint, automated tests, secret scanning, skill validation and brain validation on every PR.
- TQ-7 and TQ-8 require evaluated skills before stage submissions and maintained tests, including regression coverage for significant defects.
- Human reviewers remain responsible for AI-assisted work; members must understand merged material, record significant AI sessions and keep secrets out of AI prompts.

## How it applies to our project

The tables below paraphrase the assignment and retain its original requirement IDs. Page references refer to the PDF, not to this note.

### Second Brain requirements (page 1, section 1)

| ID | Required behaviour |
|---|---|
| SB-1 | Connect notes with wikilinks and connect them to requirement IDs, issues and PRs. |
| SB-2 | At each stage end, record what worked, what failed and what to change. |
| SB-3 | Every ADR and every skill must cite at least one distilled note. |
| SB-4 | Keep root-level agent instructions such as AGENTS.md. |
| SB-5 | Route brain changes, including AI changes, through PRs. |
| SB-6 | Every member authors notes, with contributions visible in commit history. |

### Software engineering requirements (pages 1-2, section 2)

| ID | Required deliverable or practice |
|---|---|
| SE-1 | Maintain an SRS covering functional, non-functional and skill requirements. |
| SE-2 | Produce architecture/design documentation with suitable UML/ER diagrams. |
| SE-3 | Record significant decisions in docs/adr/ and cite brain notes. |
| SE-4 | Produce a development plan and task breakdown. |
| SE-5 | Trace requirement -> issue -> PR -> test -> skill -> brain note. |
| SE-6 | Place external dependencies behind provider interfaces. |
| SE-7 | Provide user documentation and developer API documentation. |

### Shared quality and team obligations (page 2, sections 3-6)

- **TQ-7:** evaluate skills before each stage submission and record results in test documentation.
- **TQ-8:** keep tests current and add a regression test for each significant defect.
- Use incremental contributions from all members, a documented branching strategy, Issues for work/defects, at least one PR review per change, release tags and a changelog.
- Record significant AI sessions as notes explaining their goal and what worked or failed. A run-log line alone does not replace such a session note.

### Stage checkpoints (pages 2-3, section 7)

| Stage | Expected deliverables |
|---|---|
| 1 - Requirements | SRS; Obsidian PARA vault with index/log; at least ten research notes added using brain-ingest; AGENTS.md; repository and CI skeleton. |
| 2 - Design | Architecture/design documentation and diagrams; brain-refine and brain-query; initial local-check skill. |
| 3 - Testing and CI | Testing/CI plan and results; product skill with results; defect log with regression tests; stage-review notes. |
| 4 - Review | Live FR demonstration, product workflow, local-check and brain-query; a brain-to-ADR/code/test traceability walkthrough; final release tag. |

For this ledger project, the product skill is `simulate-transfer`, defined in [[financial-ledger-project-requirements]]. Stage planning is tracked in [[stage-1-requirements]]. Requirement references indicate relevance, not completed compliance.

## Open questions
- What submission dates, performance targets and assessment details will the team or professor confirm? This PDF does not give numeric targets or dates.
- Which exact URL corresponds to the named Obsidian/Claude Code second-brain reference? The PDF names it without a link.
- Which external dependencies will require provider interfaces? The project design must identify them rather than inventing dependencies to satisfy SE-6.

## Sources
- [SDLC and Workflow PDF](../resources/SDLC_and_Workflow.pdf), all three pages, ingested 2026-11-02. The repository copy is byte-identical to the supplied document.

## Links
- Product-specific obligations: [[financial-ledger-project-requirements]]
- Active stage: [[stage-1-requirements]]
- Learning guide: [[second-brain-learning-path]]
- Stage 2 application of the workflow: [[stage-2-review]]
- Stage 3 application of the workflow: [[stage-3-review]].
- Stage 4 application of the workflow: [[stage-4-review]].
