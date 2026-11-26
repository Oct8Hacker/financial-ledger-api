# Skill evaluations (TQ-7)

Evaluator: OmAghera with Codex. Date: 2026-11-25. Scope: P4 brain-skill workflows on this documentation branch. Human review remains pending.

These are observed workflow checks for the cases below. They do not establish coverage of every possible skill input. Application tests listed in ADR-004 remain planned.

| Case | Setup and expected behavior | Observed artifact | Result |
|---|---|---|---|
| B1 brain-query Mode B | Read index and supporting notes, draft Proposed ADR, mark assumptions, cite notes, add reverse links and log | ADR-004 and docs/design.md, six note link-backs and brain-query log entry | Pass for this case |
| B2 brain-ingest AI session | Search for duplicates, use AI-session template, author OmAghera, dated draft, valid links, log | ai-session-2026-11-25-p4-design created in inbox | Pass for this case |
| B3 brain-refine scoped run | Move stage-bound session to projects, preserve content and basename, index it, check links and log | Session in projects, Stage 1 review and session indexed, refine log entry | Pass for this case |

## Verification record

Executed on 2026-11-25 using the installed Python 3.12 environment:
- validate_skills.py: 3 skills, zero errors.
- validate_brain.py: 27 notes, zero errors and warnings.
- pytest -q tests: 11 passed.
- ADR/design local Markdown link targets exist and template placeholders are absent.
- Mermaid source was inspected for consistency with the prose. Rendered diagram review remains a human review item.
- Ruff is absent from the local Python environment. GitHub's CI lint job will provide the lint result.

These checks validate document structure and repository tooling. ADR application-test cases are planned, with no implementation test results claimed.

## Remaining coverage and dependencies

- Mode A missing-source/conflicting-note handling and duplicate-note ingest updates were not exercised.
- Full-vault duplicate merging and malformed-frontmatter repair were not exercised.
- The Spring Boot note cannot be moved until PR #31 merges. Its refinement is a separate follow-up.
- local-check belongs to P3. The supplied P3 evaluation draft has L1-L8 cases awaiting actual execution. Preserve and merge those rows when P3's PR lands.
- Repeat the applicable skill evaluations before the actual Stage 2 submission.
