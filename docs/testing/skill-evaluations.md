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
- local-check cases L1-L8 were executed on 2026-11-26; see the local-check section below.
- Repeat the applicable skill evaluations before the actual Stage 2 submission.

## local-check (Stage 2, SK-2)

Evaluator: Oct8Hacker with Claude Code. Date: 2026-11-26. Machine: Windows 11, Git Bash, JDK 25 (building for Java 21), Docker Desktop 29.7.2, PostgreSQL 18.7 container. Script: `skills/local-check/scripts/local-check.sh` on branch `feat/local-check`. Human review remains pending.

Port 8080 is used by another container on this machine, so the runs use `--port 8081` (except L4, which tests exactly that). Each setup change was undone after its case.

| Case | Setup | Expected | Observed | Result |
|---|---|---|---|---|
| L1 Everything works | Clean checkout, Docker running, database container stopped, `--port 8081` | Steps 0-4 PASS, `RESULT: PASS`, exit 0; server stopped and database stopped again afterwards | Steps 0-4 PASS (9 tests run, 0 failed; health `200 {"status":"ok","database":"ok"}`), exit 0; no listener on 8081 afterwards; database container `exited` | Pass |
| L2 Build broken | Added a source file with a syntax error | Step 1 FAIL naming the problem; steps 2-4 SKIP; exit 1 | Step 1 FAIL: "checkstyle: ... while processing ... BrokenOnPurpose.java: IllegalStateException occurred while parsing file" (Checkstyle runs before the compiler); steps 2-4 SKIP; exit 1 | Pass |
| L3 A test fails | Added a test that always fails | Step 2 FAIL naming that test; steps 3-4 SKIP; exit 1 | Step 2 FAIL: "10 run, 1 failed, 0 errors, 0 skipped: FailingOnPurposeTest.alwaysFails"; steps 3-4 SKIP; exit 1; no listener on 8081; database stopped | Pass |
| L4 Port busy | Default port 8080, already used by another container | Step 0 FAIL (port in use); steps 1-4 SKIP | Step 0 FAIL: "port 8080 is already in use; stop that process or use --port"; steps 1-4 SKIP; exit 1 | Pass |
| L5 Docker not running | **Simulated** by pointing `DOCKER_HOST` at a non-existent pipe, so `docker info` fails as when Docker Desktop is stopped (Docker Desktop itself was not stopped) | Step 0 FAIL (Docker not running); steps 1-4 SKIP | Step 0 FAIL: "Docker is not running (docker info failed)"; steps 1-4 SKIP; exit 1 | Pass |
| L6 Database down after start | Ran with `--keep-running --port 8081`, stopped the `db` container, called `curl -i http://localhost:8081/v1/health` | 503 `application/problem+json`, no SQL or stack trace (IF-10, IF-11) | `503`, `application/problem+json`, `{"detail":"The database did not respond. Try again later.","status":503,"title":"Database unavailable","type":"/problems/database-unavailable"}` after 5 s; server then stopped by hand | Pass |
| L7 No secrets in output | Searched the L1 and L3 reports and every `target/local-check/*.log` for the database password, for 32-byte base64 values and for `LEDGER_*_KEY=` | None found | 0 hits for each search | Pass |
| L8 Cleanup | After L1 and L3; plus a run with the database container already running | No process left on the port; database container in the state it was found | No listener on 8081 after L1 or L3; database stopped after runs that started it; already-running database still `running` after its run | Pass |

These cases exercise the script's step reporting, failure detection and cleanup on one Windows machine. Not covered: macOS and Linux shells, PowerShell without Git Bash, JDK older than 21, and a step running out of its time limit. Repeat on another member's machine before the Stage 2 submission.
