---
title: "Building and closing Stages 3 and 4 with Claude Code"
type: ai-session
author: Oct8Hacker
created: "2026-11-30"
updated: "2026-11-30"
tags: [ai-session, stage-review, code-review, testing]
requirements: [FR-1, FR-2, FR-3, FR-4, FR-5, SK-1, SK-2, TQ-7, TQ-8, SE-5, SB-2, SB-5]
sources: ["Claude Code sessions with Oct8Hacker, 2026-11-29 to 2026-11-30", "PR #55", "PR #56", "PR #57", "PR #60", "PR #68", "PR #69", "Reviews on PR #53, #59, #61, #62, #63, #65, #66"]
status: draft
---

# Building and closing Stages 3 and 4 with Claude Code

**Tool / model:** Claude Code (Claude Opus), in the Claude desktop app on Windows 11

**Goal:** Implement my Stage 3 work packages, fix review findings on them, review teammates' PRs, and prepare the Stage 4 demonstration and releases. Every commit, push, review and merge waited for my explicit go-ahead. Teammates reviewed every PR before it merged ([[stage-3-review]], [[stage-4-review]]).

Scope: the sessions behind #55 onwards. W1 (#46) and ADR-002 (#49) came from earlier sessions and are not covered here.

## What worked

- **Test first, then mutation checks.** New behaviour got a failing test before the code. After a fix, the old code was put back to prove the test catches it:
  - restoring W3's old commit classifier failed the two `40003` assertions;
  - removing `@Transactional` from wallet creation failed the W2 rollback test (#56);
  - dropping the "transfers only" filter failed the transfer-read test (#60).
- **Baseline runs for review fixes.** Each `local-check` fix in #57 was rerun against the previous script, which showed the bug was real: the old script sent the admin key to a decoy proxy and passed a balance mismatch. The #68 isolation fixes did the same against the first scripts.
- **Independent checks of teammates' work.** Reviews checked the cited CI runs, pinned test links, anchors and counts, rather than trusting the PR text. Running #62's `simulate-transfer` on Windows found four portability bugs that the Linux evaluation could not show. With the fixes it passed six of six.
- **Secrets stayed out of prompts and output.** Test and demo keys were generated at run time and never printed, and reports and logs were searched for them after each run.
- **Live demo tooling** (#68). The FR-1 to FR-5 runbook was rehearsed end to end, 28 of 28 checks, with isolation cases D1–D4 and E1–E6 recorded in it.

## What failed or needed correction

These are mistakes in the AI-assisted work. Most were caught by a teammate's review, the rest by my own checks.

- **Commit outcome (DEF-03, #55).** The first W3 classifier released the idempotency claim for any SQLState at COMMIT. OmAghera showed that `40003` (completion unknown) could then allow a second posting. It became an allowlist of states that prove a rollback, plus a test where the server commits but the client sees the connection drop.
- **local-check (DEF-04, #57).** The first version of the reconciliation request honoured proxy variables and `.curlrc`, so the admin key could leave the machine. It also passed reconciliation mismatches under throwaway keys, and wrote a genesis record into a folder the user had configured. OmAghera found all three. During the baseline run, curl's trace output with the evaluation key was written to a local report; the report was deleted.
- **405 responses (#60).** They lacked a Problem Details `type` and `Cache-Control: no-store`. OmAghera caught it, and one shared handler fixed every route.
- **Demo scripts (#68): three review rounds.**
  - Isolation: inherited Spring and Flyway settings, teardown ownership, a remote Docker engine.
  - Cleanup races: state deleted when Docker could not answer, two starts at once, a stop during startup.
  - Two Windows problems I found while testing the fixes: the JVM inherited the caller's output handles, and `$null` does not delete an environment variable in PowerShell.

  The isolation rules already existed in `local-check` but were not reused at first.
- **Reporting errors.** The rehearsal count was reported as 29 checks before a recount found 28. The runbook, PR text and review reply were corrected.
- **Test hygiene.** A W2 mutation run committed an orphan account into the local `ledger_test` database, and the container was removed. A `simulate-transfer` test run left an orphaned JVM, which I stopped by hand.
- **Tooling friction.** Python wrote CRLF line endings on Windows, and shell heredoc quoting broke several scripts. Both were caught by `git diff --check` and syntax checks before commit.

## What we changed after human review

- DEF-03 and DEF-04 are in the [defect log](../../docs/testing/defect-log.md) with their regression tests.
- Any new script that starts the API begins from `local-check`'s isolation rules: a local Docker engine only, an explicitly built environment, and cleanup limited to the resources it recorded.
- Before posting, every review checks the claims it repeats: CI run IDs, test counts and links.
- The tool's automatic mode blocked resolving reviewers' threads on my own PRs without an explicit instruction from me. Threads were resolved only after the reviewer had approved and I asked for it.

## Output

- **PRs:** #55 (W3 posting), #56 (W2 wallets), #57 (local-check), #60 (transfer reads), #68 (Stage 4 demo runbook and FR-3 walkthrough), #69 (Stage 4 closeout).
- **Reviews:** #53, #59, #61, #62, #63, #65 and #66.
- **Tags:** `v0.3` and `v1.0`.
- **Related notes:** [[idempotency-keys]], [[database-locking]], [[ledger-hash-chain]].

## Links

- Related: [[stage-3-review]], [[stage-4-review]], [[sdlc-workflow-requirements]]
