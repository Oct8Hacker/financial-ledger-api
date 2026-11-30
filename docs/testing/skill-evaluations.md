# Skill evaluations (TQ-7)

Evaluator: OmAghera with Codex. Date: 2026-11-25. Scope: P4 brain-skill workflows on this documentation branch. Reviewed by coDEmaVEriCK06 and merged in [PR #33](https://github.com/Oct8Hacker/financial-ledger-api/pull/33).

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
- The Spring Boot refinement from the first evaluation was completed in the November 27 rerun.
- local-check cases L1-L8 were executed on 2026-11-26; see the local-check section below.
- Repeat the applicable skill evaluations before the actual Stage 2 submission.

## Stage 2 brain-workflow rerun (2026-11-27)

OmAghera with Codex repeated the three workflows against the Stage 2 closeout material.

| Case | Expected | Observed |
|---|---|---|
| B1, query Mode B | Use the workflow note to draft a document with references, a link back and a log entry. | Drafted [stage-2-review](../../brain/projects/stage-2-review.md), cited the workflow note and added its reverse link and log entry. This run used a stage review as the document type. |
| B2, ingest | Check the vault for an existing session, then create a dated draft in the inbox using the AI-session template and log the run. | Created the [closeout session](../../brain/projects/ai-session-2026-11-27-stage-2-review.md) with author, source and related notes. B3 subsequently moved it. |
| B3, refine | File the stack research and stage records under PARA, preserve note names, repair incoming links, update the index and log. | Moved three notes, indexed them and updated all six incoming ADR-001 links. The Spring Boot note content was preserved. |

## Stage 3 brain-workflow rerun (2026-11-29)

OmAghera with Codex repeated the workflows on the Stage 3 closeout branch. Each result applies to the case described below. Reviewed by Oct8Hacker and merged in [PR #61](https://github.com/Oct8Hacker/financial-ledger-api/pull/61).

| Case | Expected | Observed | Result |
|---|---|---|---|
| B1, query Mode B | Draft a stage review that cites the workflow note, links back from that note, and records the run. | The [draft review](../../brain/projects/stage-3-review.md) points to the workflow criteria and links its PR, CI, and benchmark evidence. The [workflow note](../../brain/resources/sdlc-workflow-requirements.md#links) links back, and the [brain log](../../brain/log.md) records the draft. | Pass |
| B1a, query Mode A | Answer how to find a transfer after key expiry and how a reversal is represented. Cite the vault notes used. | The [recorded answer](../../brain/projects/ai-session-2026-11-29-stage-3-evaluations.md#query-evaluation) explains permanent reference lookup and the separate reversal posting using the idempotency and immutable-ledger notes. | Pass |
| B2, ingest | Check for duplicates, use the session template, file a dated draft in inbox, and log the run. | The [session note](../../brain/projects/ai-session-2026-11-29-stage-3-evaluations.md) passed brain validation while in inbox with its author, source, dates, and wikilinks. | Pass |
| B3, refine | Move the stage-bound session to projects, preserve the name and contents, update the index, and log the move. | The filename and SHA-256 digest matched after the move. The [index](../../brain/index.md#ai-sessions) and log link to the session, and brain validation passed again. | Pass |

## local-check (Stage 2, SK-2)

Evaluator: Oct8Hacker with Claude Code. Date: 2026-11-26/27 (rerun after OmAghera's reviews of PR #39; L1-L12 from 2026-11-26, L13 added on 2026-11-27 after the JVM-options fix, with L4, L5, L5b and L11 rechecked on that version). Machine: Windows 11, Git Bash, JDK 25 (building for Java 21), Docker Desktop 29.7.2, PostgreSQL 18.7 container. Script: `skills/local-check/scripts/local-check.sh` on branch `feat/local-check`. Reviewed by OmAghera and merged in [PR #39](https://github.com/Oct8Hacker/financial-ledger-api/pull/39).

Port 8080 is used by another container on this machine, so runs use `--port 8081` (except L4, which tests exactly that). "Owned JVMs" counts `java.exe` processes carrying this run's `-Dlocalcheck.run=` marker. Each setup change was undone after its case. Interruptions were sent as SIGTERM from the test harness; Ctrl-C (SIGINT) uses the same handler.

| Case | Setup | Expected | Observed | Result |
|---|---|---|---|---|
| L1 Everything works | Database container stopped before the run | Steps 0-4 PASS, exit 0; afterwards no owned JVM, port free, database stopped again | Steps 0-4 PASS (9 tests, health `200 {"status":"ok","database":"ok"}`), exit 0; owned JVMs 0, no listener on 8081, database `exited` | Pass |
| L2 Build broken | Source file with a syntax error | Step 1 FAIL naming the problem; steps 2-4 SKIP; exit 1 | Step 1 FAIL: "checkstyle: ... BrokenOnPurpose.java: IllegalStateException occurred while parsing file" (Checkstyle runs before the compiler); 2-4 SKIP; exit 1; owned JVMs 0 | Pass |
| L3 A test fails | Test that always fails | Step 2 FAIL naming the test; 3-4 SKIP; exit 1 | Step 2 FAIL: "10 run, 1 failed ...: FailingOnPurposeTest.alwaysFails"; 3-4 SKIP; exit 1; owned JVMs 0, port free | Pass |
| L4 Port busy | Default port 8080, used by another container | Step 0 FAIL; 1-4 SKIP | Step 0 FAIL: "port 8080 is already in use; stop that process or use --port"; exit 1 | Pass |
| L5 Docker not running | **Simulated**: `DOCKER_HOST` set to a non-existent local pipe, so `docker info` fails | Step 0 FAIL | Step 0 FAIL: "Docker is not running (docker info failed)"; exit 1 | Pass |
| L5b Docker is remote | `DOCKER_HOST=tcp://192.0.2.10:2375` | Step 0 FAIL before any remote call | Step 0 FAIL in under 1 s: "Docker does not point at the local engine ..."; exit 1 | Pass |
| L6 Database down after start | After L12a's run (server kept running), stopped the `db` container, called `curl -i .../v1/health` | 503 `application/problem+json`, no SQL or stack trace (IF-10, IF-11) | `503`, `application/problem+json`, `/problems/database-unavailable` body, after 6 s | Pass |
| L7 No secrets | Searched the report, every `target/local-check/*.log` and the command lines of every process the run started (sampled each second) for the database password, 32-byte base64 values and `LEDGER_*_KEY=` | None found | 0 hits in output and logs; 12 distinct command lines sampled, 0 hits (database settings are exported, not passed as arguments) | Pass |
| L8 Cleanup | After L1, L2, L3 and L9; plus L10c | No owned JVM or listener left; database in the state it was found | Owned JVMs 0 and no listener after each run; database stopped after runs that started it, still `running` in L10c | Pass |
| L9 Common database overrides | A decoy listener on 127.0.0.1:59999 recording every connection; ran with `DB_URL`, `TEST_DB_URL`, `SPRING_DATASOURCE_URL` and `SPRING_FLYWAY_URL` pointing at it and `SPRING_PROFILES_ACTIVE=decoy` | PASS against the local container; zero connections to the decoy; preflight names the ignored variables | Steps 0-4 PASS; preflight "ignored: DB_URL TEST_DB_URL SPRING_DATASOURCE_URL SPRING_FLYWAY_URL SPRING_PROFILES_ACTIVE"; **0 decoy connections for the variables listed in this case**. Control: starting the jar directly with `SPRING_DATASOURCE_URL` at the decoy made 1 decoy connection, so the decoy does detect connections | Pass |
| L10 Interruption | (a) during the build; (b) while the server JVM is starting; (c) during the build with the database already running; (d) once the server is listening | Exit 130, `RESULT: INTERRUPTED at step N`; owned processes stopped; database stopped only if this run started it | (a) exit 130 at step 1, owned JVMs 1 → 0, database `exited`; (b) exit 130 at step 3, server JVM stopped, port free; (c) exit 130, owned JVMs 0, database still `running`; (d) exit 130 at step 3, port free, database `exited` | Pass |
| L11 `--port` validation | `--port` with no value (alone and last), `0`, `65536`, `abc`, `99999999999`, an unknown option | Exit 2 at once with a usage message; no loop | All exit 2 within 1 s with "--port needs a value", "--port must be a number from 1 to 65535" or "unknown option" | Pass |
| L12 `--keep-running` | (a) a successful run; (b) a run where a test fails | (a) server and database left running and answering; (b) everything this run started is stopped | (a) exit 0, server answered `200`, database `running` (stopped by hand afterwards); (b) exit 1 at step 2, owned JVMs 0, port free, database `exited` | Pass |
| L13 No secrets from JVM options | (a) `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS` and `MAVEN_OPTS`, one at a time, set to `-Dspring.datasource.password=LOCAL_CHECK_DUMMY_ONLY` (a dummy, never a real credential); (b) `JAVA_TOOL_OPTIONS=-Dlc.dummy=LOCAL_CHECK_DUMMY_ONLY_2` (no Spring settings), full run. Control: plain `java -version` with (a) prints `Picked up JAVA_TOOL_OPTIONS: ...` including the dummy as its first line | (a) step 0 FAIL naming the variable, before any build, test or server step (the version probe runs with these variables removed); (b) PASS; in both, the dummy appears in no report and no log | (a) all four: step 0 FAIL "Spring or database settings found in: <variable>; unset them (values not shown)", exit 1, 0 files containing the dummy; (b) steps 0-4 PASS, preflight "ignored: JAVA_TOOL_OPTIONS", 7 log files written, 0 containing the dummy; report header `java version "25.0.1"` only | Pass |

The reviews of PR #39 found four gaps (database not enforced, no cleanup on interruption, `--port` loop, and JVM options leaking through `java -version` output). This evaluation also caught two script bugs before these rows were recorded: on Windows the server JVM's parent is not the shell, so stopping the shell's process tree missed it (fixed with the per-run marker), and the build marker briefly leaked into the server's wrapper command line, which made the build cleanup stop a `--keep-running` server and showed the local database password in a command line (fixed by exporting settings in a subshell).

The original run left macOS and Linux shells, PowerShell without Git Bash, JDK versions older than 21, a step timeout, an interactive Ctrl-C and a stopped Docker Desktop untested. It used SIGTERM and simulated unavailable Docker in L5. The independent run below adds a second machine and a build timeout.

### Independent Stage 2 evaluation

Evaluator: Taneesh-Bhojawala with Codex. Date: 2026-11-27. Environment: Windows 11, Git Bash, Temurin JDK 21.0.12.1, Docker Desktop and PostgreSQL 18. The runs used a disposable checkout and a dedicated Compose project. The baseline was PR #39 revision `7be618b`, whose script was carried into the merge.

| Case | Setup and expected behavior | Observed | Result |
|---|---|---|---|
| L1 Second-machine run | Run the merged script against a fresh local database. Build, test, start, check health and clean up. | Steps 0–4 passed, with 9 Java tests and HTTP 200 from the database-backed health endpoint. The server and evaluation database stopped after the run. | Pass |
| L14 Build timeout | In the disposable copy, make the Maven wrapper wait past the configured 300-second limit. The build step should fail, skip later steps and clean up. | The baseline script recorded the timeout after 300 seconds in the log. Step 1 reported failure and exit code 1. Steps 2–4 were skipped. Step 1 took about 310 seconds including process cleanup, and the evaluation database stopped. | Pass |
| L15 Hikari JDBC URL override | Set `SPRING_DATASOURCE_HIKARI_JDBCURL` to a local decoy. Expect no decoy connections and a successful run against the local container. | The baseline made 2 decoy connections and failed at step 2. With Spring variables removed by prefix, the run made **0 decoy connections**, passed all 9 Java tests and returned HTTP 200 from health. | Pass with fix |
| L16 Maven test database override | Pass a decoy `TEST_DB_URL` through `MAVEN_ARGS`. Expect no decoy connections and a successful run against the local container. | The baseline made 2 decoy connections and failed at step 2. With `MAVEN_ARGS` cleared, the run made **0 decoy connections**, passed all 9 Java tests and returned HTTP 200 from health. | Pass with fix |
| L17 Lowercase Spring datasource override | Set `spring_datasource_url` to a local decoy. Expect the report to list that name, no decoy connections and a successful run against the local container. | PR #43 revision `86c9335` made 2 decoy connections and failed at step 2 with 5 test errors. With name matching that ignores case, preflight listed `spring_datasource_url`, the run made **0 decoy connections**, all 9 Java tests passed and health returned HTTP 200. | Pass with fix |

A separate Linux container check confirmed that dotted and hyphenated Spring names, including `spring.datasource.url` and `Spring-Flyway.Url`, were removed from the subprocess environment while the script's local database URLs remained set. This check exercised the environment filter on Linux. The full L17 run used Git Bash on Windows.

The Windows/JDK 21 evaluation also exercised deliberate build and test failures, invalid arguments, an occupied port, unavailable Docker via a nonexistent local pipe, JVM option redaction with dummy values, SIGTERM during build and server startup, and cleanup with an already running database. The health check returned HTTP 503 with problem details after the evaluation database was stopped. Secret checks searched known dummy values and the local test password. Generated keys were outside that exact-value check.

### Stage 3 update: stable keys and local reconciliation

Evaluator: Oct8Hacker with Claude Code. Date: 2026-11-29. Machine: Windows 11, Git Bash, JDK 25 (building for Java 21), Docker Desktop 29.7.2, PostgreSQL 18.7, in a dedicated Compose project. Change under test: step 3 takes `LEDGER_HMAC_KEY` and `LEDGER_ADMIN_KEY` from the environment or `.env` (read by name, never sourced) and points `LEDGER_CHECKPOINT_DIR` at `.local/checkpoints`; step 4 also calls `GET /v1/reconciliation`, with the admin key sent to curl on stdin. These follow-ups were promised in the #48 and #50 reviews. OmAghera [requested changes on `56ebfaf`](https://github.com/Oct8Hacker/financial-ledger-api/pull/57#pullrequestreview-6102117854) after reviewing the diff and reported evaluations. The fixes are documented below.

| Case | Setup and expected behavior | Observed | Result |
|---|---|---|---|
| L18 Throwaway keys, fresh ledger | No keys anywhere, new database, no `.local`. Expect throwaway keys, a new genesis record and reconciliation `ok`. | Steps 0–4 PASS: "throwaway keys, checkpoints in .local/checkpoints"; `0000000000.anchor` held the genesis record (sequence 0, 32 zero bytes); "health ok; reconciliation ok". | Pass |
| L19 Keys from `.env`, no secrets | `.env` with both keys (one quoted). Sample every process command line once a second during the run. Expect the keys to be used and to appear nowhere. | Steps 0–4 PASS: "keys from .env or the environment"; the existing genesis record was reused byte for byte. Both key values: 0 hits in the report, 0 in `target/local-check` logs and bodies, and 0 in 6,247 sampled command lines (150 from this run's JVMs). | Pass |
| L20 Only one key set | `.env` with only `LEDGER_HMAC_KEY`, then only `LEDGER_ADMIN_KEY`. Expect step 3 to fail before starting the server, with the reason in `step-3.log`. | Both: step 3 FAIL "set both LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY (environment or .env), or neither", step 4 SKIP, exit 1, the same text in `step-3.log`, database stopped as found. The first run found the stale-log gap, fixed before the second. | Pass with fix |
| L21 Mismatch with own keys | Owner-role insert of one deposit pair with bogus hashes into the local `ledger` database; `.env` keys set. Expect step 4 FAIL with the reset hint. | Step 4 FAIL "reconciliation mismatch with stable keys: see reconciliation-body.json (entries from an older key? reset with docker compose down -v)"; the body showed `hash_chain` `hash_mismatch` at sequence 1. Exit 1. | Pass |
| L22 Mismatch with throwaway keys | The same database, no keys. Expect PASS with a note that explains it. | Step 4 PASS "health ok; reconciliation mismatch (expected with throwaway keys and earlier entries: set LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY in .env)". Exit 0. Superseded: the PR #57 review showed this passes mismatches that have nothing to do with the key; see L22b and L24. | Replaced |


Not covered: a real posting (W3 and the money endpoints are not on `main` yet, so these cases used a direct owner-role insert), macOS and Linux shells, and an unreadable checkpoint folder (G4 covers a failed listing at function level). The evaluation database and `.local` were removed afterwards.

### Stage 3 update: PR #57 review fixes

Evaluator: Oct8Hacker with Claude Code. Date: 2026-11-29. Same machine and versions as above, a dedicated Compose project, fresh database per series. Changes under test: both API requests use `curl -q --noproxy '*'` against `127.0.0.1`; a `mismatch` fails when a key-independent check (`currency_totals`, `wallet_balances`, `transaction_balance`) fails, and is `INCONCLUSIVE` (exit 3) when only `hash_chain` fails under throwaway keys; only the script-managed `.local/checkpoints` is initialized, atomically and without replacing an existing anchor; throwaway keys are checked to be canonical 32-byte Base64. Each review case was also run with the script from 56ebfaf ("baseline"). OmAghera [re-reviewed `3e6d6a2`](https://github.com/Oct8Hacker/financial-ledger-api/pull/57#pullrequestreview-6102234681), confirmed the three original findings were addressed, and requested two further changes to step 4 reporting.

| Case | Setup and expected behavior | Observed | Result |
|---|---|---|---|
| L18 again | No keys, new database, no `.local`. Expect PASS and a genesis record with no temporary file left. | Steps 0–4 PASS, exit 0; `.local` held only `checkpoints/0000000000.anchor` (sequence 0, 64 zero hex digits). Repeated after the key-generation fix: PASS, exit 0. | Pass |
| L23 Proxy and curl config | `.env` keys; `HTTP_PROXY`, `http_proxy`, `ALL_PROXY` and `all_proxy` set to a decoy listener on `127.0.0.1:18999`, `NO_PROXY` empty, and `CURL_HOME` with a `.curlrc` that sets the same proxy and `trace-ascii`. Expect no decoy connection and no trace. | Fixed: steps 0–4 PASS, exit 0, 0 decoy connections, no trace output, keys in no report or log. Baseline: both requests went to the decoy (`GET http://localhost:8080/v1/health` and `/v1/reconciliation`), the trace output included the `X-Admin-Key` header, and step 4 failed with HTTP 000. That baseline report was deleted. | Pass |
| L22b Hash chain only, throwaway keys | Owner-role insert of one balanced INR deposit pair with bogus hashes (stored balances moved too), no keys. Expect INCONCLUSIVE, not PASS. | Fixed: step 4 INCONCLUSIVE, failed checks `hash_chain`, "RESULT: INCONCLUSIVE at step 4", exit 3. Baseline: step 4 PASS, exit 0. | Pass |
| L24 Balance mismatch, throwaway keys | Add an unbalanced deposit pair (stored balances not moved), no keys. Expect FAIL naming the check. | Fixed: step 4 FAIL "reconciliation mismatch in wallet_balances", failed checks `hash_chain wallet_balances`, exit 1. The baseline run stopped at step 3 because its generated admin key was rejected as not canonical Base64; see L26. The baseline's step 4 branch passes any mismatch under throwaway keys, as L22b shows. | Pass |
| L25 Configured checkpoint folder | `LEDGER_CHECKPOINT_DIR` set to an existing empty folder. Expect it passed through and never written. | Step 3 PASS "(configured, not written)"; the folder still had 0 entries afterwards; reconciliation answered 503 for the missing anchor, so step 4 FAIL, exit 1. | Pass |
| L26 Throwaway key generation | Generate 200 keys; then make `/dev/urandom` fail, then both sources. Expect only canonical 44-character keys, the openssl fallback, then a step 3 failure instead of a bad key. | 200 of 200 valid; openssl fallback gave a valid key; with both sources failing, the function returned nothing, which step 3 reports as "could not generate throwaway keys". | Pass with fix |

Function-level cases for the genesis writer, run against the function extracted from the script:

| Case | Expected | Result |
|---|---|---|
| G1 New folder | Created, one anchor, no temporary file left | Pass |
| G2 Existing anchor | Left byte for byte | Pass |
| G3 Anchor appears between the listing and the publish | Not replaced; success | Pass |
| G4 Listing fails | Error; nothing written | Pass |
| G5 Folder cannot be created | Error | Pass |
| G6 Temporary file cannot be written | Error; no anchor | Pass |

### Stage 3 update: PR #57 second review

Evaluator: Oct8Hacker with Claude Code. Date: 2026-11-29. Same machine and versions as above. Changes under test: under throwaway keys, step 4 is `INCONCLUSIVE` only when every `hash_chain` failure has the reason `hash_mismatch`; any other reason fails as a structural break. Step 4 output points at `reconciliation-body.json` or the 503 problem details and never suggests `docker compose down -v`. Each synthetic case was also run with the script from 3e6d6a2 ("baseline"). OmAghera [approved `d08a5ae`](https://github.com/Oct8Hacker/financial-ledger-api/pull/57#pullrequestreview-6102848245) after checking Bash syntax and 12 synthetic response cases, including exit codes and the absence of reset hints.

| Case | Setup and expected behavior | Observed | Result |
|---|---|---|---|
| L27 Sequence gap, throwaway keys | Fresh database, one PASS run, then an owner-role insert of entries at sequences s+2 and s+3 (nothing at s+1), no keys. Expect FAIL, not INCONCLUSIVE. | Step 4 FAIL "hash_chain sequence_gap is a structural break that no key explains", reasons `sequence_gap`, exit 1. | Pass |
| L22b again | Fresh database, one PASS run, then the balanced deposit pair with bogus hashes, no keys. Expect INCONCLUSIVE. | Step 4 INCONCLUSIVE "hash_mismatch under throwaway keys cannot be told apart from tampering", reasons `hash_mismatch`, exit 3. | Pass |

Both series started with a fresh-database run that passed steps 0–4 (exit 0). No report or log contains a key or `down -v`.

Synthetic cases run the script's step 4 block unchanged, with only the HTTP call replaced by a stub that serves a fixed response. Every case also checks that the output does not contain `down -v`.

| Case | Response | Expected | Fixed | Baseline |
|---|---|---|---|---|
| S1 | `ok` | PASS | Pass | Pass |
| S2 | `hash_chain` `hash_mismatch`, throwaway keys | INCONCLUSIVE | Pass | Verdict right, but suggests `down -v` |
| S3 (6 cases) | `hash_chain` with `sequence_gap`, `predecessor_mismatch`, `invalid_entry_metadata`, `checkpoint_mismatch`, `checkpoint_entry_missing` or `head_mismatch`, throwaway keys | FAIL "structural break" | Pass | Fail (INCONCLUSIVE) |
| S4 | `hash_chain` `hash_mismatch`, stable keys | FAIL | Pass | Verdict right, but suggests `down -v` |
| S5 | `hash_chain` `sequence_gap`, stable keys | FAIL naming the reason | Pass | Fail (no reason, suggests `down -v`) |
| S6 | `wallet_balances` and `hash_chain`, throwaway keys | FAIL naming `wallet_balances` | Pass | Pass |
| S7 | `currency_totals`, throwaway keys | FAIL naming `currency_totals` | Pass | Pass |
| S8 | HTTP 503 with problem details | FAIL pointing at the problem details | Pass | Fail (only "see step-4.log") |
| S9 | `hash_chain` failure with no reason, throwaway keys | FAIL | Pass | Fail (INCONCLUSIVE) |

Fixed: 14 of 14. Baseline: 3 of 14.

## simulate-transfer (Stage 3, SK-1.1–SK-1.6, TQ-7)

Evaluator: coDEmaVEriCK06 with Codex. Run on 2026-11-29 on Linux with JDK 21 and Python 3.14.4. API baseline `f7f4f6d` includes W7 PR #53. The API listened on loopback and used a fresh PostgreSQL 18.7 container on a separate loopback port, a fresh genesis checkpoint and throwaway keys. The original run used an external cleanup trap and checked the server log for key values. The final runner repeated all six scenarios with the same outcomes and managed its own cleanup. Oct8Hacker [approved `088d30b` on PR #62](https://github.com/Oct8Hacker/financial-ledger-api/pull/62#pullrequestreview-6104037444) after re-reviewing the portability fixes and running the Windows evaluation below.

| Case | Expected | Observed | Result |
|---|---|---|---|
| ST1 Setup (SK-1.1) | Healthy API and two new same-currency wallets with zero balances. | Health HTTP 200 with database ok. Two new INR wallets read 0 and 0. | Pass |
| ST2 Funding (SK-1.1–SK-1.2) | Fund through the deposit API and record balances 1,000 and 100. | Both deposits returned 201. Wallet reads and one deposit credit per wallet confirmed starting balances 1,000 and 100. | Pass |
| ST3 Transfer (SK-1.3) | Transfer 300. Expect 201, balances 700 and 400 and one transfer posting. | HTTP 201. The sender history had one 300 debit and the recipient history one 300 credit for the same transfer ID. Balances 700 and 400. | Pass |
| ST4 Same-key replay (SK-1.3, FR-2) | Match status, exact response body bytes and Location. The transfer posts once. | Both responses were HTTP 201 with all 311 bytes equal and identical Location. Both histories still had exactly the original deposit and transfer entries. Balances stayed 700 and 400. | Pass |
| ST5 Concurrent debits (SK-1.4, FR-3) | Two concurrent 500-unit requests with distinct keys and references produce one success and one insufficient-funds rejection. | HTTP 201 and HTTP 422 with problem type `/problems/insufficient-funds`. Exactly one new transfer debit and credit. Final balances 200 and 900. | Pass |
| ST6 Reconciliation (SK-1.5, FR-5) | HTTP 200 with `ok` and all four checks passing. | Currency totals, wallet balances, transaction balance and hash chain all passed with zero failures. | Pass |
| ST7 Reporting (SK-1.6) | Report every step without printing the admin key. | Six PASS lines, overall exit 0. A literal-value check found neither generated key in the final runner output. The runner discards server output. | Pass |

**Cleanup verification.** A harness invoked the final runner with the packaged jar twice. The first invocation passed. The second substituted an invalid admin key on the client side. The first five steps passed, reconciliation returned HTTP 401 and the runner exited 1. After each invocation the JVM had exited, the API port no longer accepted connections, and the container, anonymous database volume and checkpoint directory were gone. Neither generated key appeared in either report.

Commands from the worktree root:

```sh
./mvnw -B -DskipTests package
python3 skills/simulate-transfer/scripts/simulate-transfer.py --jar target/financial-ledger-api-0.0.1-SNAPSHOT.jar
python3 scripts/validate_skills.py
python3 scripts/validate_brain.py
python3 -m pytest -q tests
git diff --check
```

The skill validator checked five skills with zero errors. The brain validator checked 30 notes with zero errors and warnings. All 11 Python validator tests passed.

The posting assertions use `GET /v1/wallets/{walletId}` and `GET /v1/wallets/{walletId}/transactions`. The replay check compares the Location header without following it. The transfer read and 405 cases in the separate system test plan are outside this skill evaluation.

### PR #62 portability review

| Environment | Revision and scope | Result |
|---|---|---|
| Windows 11, Docker Desktop, Python 3.14.7, JDK 25 | Oct8Hacker tested `89b225b` and a scratch copy with the four Windows fixes. | The PR head had startup, checkpoint and teardown failures. The scratch copy passed all six steps and exited 0. The reviewer verified that the container, temporary directory and JVM were gone. [Review](https://github.com/Oct8Hacker/financial-ledger-api/pull/62) |
| Linux, PostgreSQL 18.7 | Local follow-up patch, with the same packaged API. | All six steps passed, including identical 311-byte replay and unchanged histories. Forced HTTP 401 at reconciliation exited 1. Both runs removed the API listener, JVM, container, database volume and checkpoint directory. Neither generated key appeared in either report. |
| Windows 11, Docker Desktop, Python 3.14.7, JDK 25 | Oct8Hacker ran the script at `088d30b`, then forced HTTP 401 in a scratch copy by supplying a different admin key to the client. | The normal run passed all six steps and exited 0. The forced run passed the first five steps, received HTTP 401 at reconciliation and exited 1. Both runs left no container, temporary directory or JVM, and the Docker volume count was unchanged. The API port had no listener after the forced run. Neither generated key appeared in either report. [Windows results](https://github.com/Oct8Hacker/financial-ledger-api/pull/62#pullrequestreview-6104037444) |

The Linux follow-up also verified the Windows Docker and process-tree command arguments with mocks, and confirmed that a Docker removal failure preserves the original Docker startup error.

## Stage 4 rehearsal (2026-11-30)

OmAghera with Codex rehearsed the workflows on the tagged `v0.3` application revision `6c91908` using Windows 11 build 26300, Git Bash, Python 3.12.5, JDK 25.0.1, Docker 29.7.2, and disposable PostgreSQL 18.7. These results record the rehearsal ahead of the team's live presentation.

| Workflow | Command or case | Observed result |
|---|---|---|
| `local-check` | `bash skills/local-check/scripts/local-check.sh --port 18092` | All five steps passed. The build and 265 Java tests passed, the API started, and health and reconciliation both reported OK. |
| `simulate-transfer` | `python skills/simulate-transfer/scripts/simulate-transfer.py --jar target/financial-ledger-api-0.0.1-SNAPSHOT.jar` | Six steps passed and the runner exited 0. The retry matched all 311 response bytes and the Location, with unchanged balances and histories. The concurrent debits returned one 201 and one 422. Final balances were 200 and 900 minor units, and all four reconciliation checks passed. |
| Packaged API | `python scripts/verify_stage3.py target/financial-ledger-api-0.0.1-SNAPSHOT.jar --suite e2e` | All five scenarios passed. E2E-05 checked healthy and discrepant scans, unavailable checkpoint storage, authorization, and unchanged ledger rows. |
| Brain query | [FR-5 example](../fr-5-walkthrough.md#brain-query) | The answer cites the hash-chain note and follows its reasoning to ADR-004, W5/W6, and the reconciliation tests. |
