---
name: brain-query
description: Answer questions using only the team's second brain, citing the notes used, or draft a project document (SRS section, ADR, design note) from the brain's notes. Use when someone asks "what does the brain say about…", "why did we decide…", "draft the SRS/ADR for…", or during the Stage 4 live demo.
---

# brain-query

Answer from what the team has actually written down, and draft documents grounded in it.

## Inputs
- **Question** or **document request** (e.g. "draft ADR for idempotency strategy").
- **Author:** the GitHub username of the team member asking.

## Mode A: Answer a question
1. **Read `brain/index.md`** to find candidate notes, then search `brain/` (titles, tags, `requirements`, body text).
2. **Read** the relevant notes. Follow their `[[links]]` one level deep if needed.
3. **Answer only from the brain.**
   - Cite every claim with the note it came from, e.g. `Keys must be checked inside the transaction ([[idempotency-keys]]).`
   - If notes disagree, say so and cite both.
   - **If the brain doesn't cover it, say so clearly.** Don't fill the gap with outside knowledge unless the user asks, and label any such knowledge as "not from the brain". Suggest running `brain-ingest` on a source to fill the gap.
4. End with a **"Notes used"** list.

## Mode B: Draft a document
1. Identify the document type and target location:
   - SRS section → `docs/srs.md`
   - ADR → `docs/adr/ADR-NNN-kebab-title.md` (next free number), Nygard format: Title, Status (`Proposed`), Context, Decision, Consequences, References
2. Gather the relevant notes (as in Mode A).
3. Write the draft. Every ADR and every section that relies on a note **cites it in a References section (SB-3)**. Mark assumptions not backed by a note as `**ASSUMPTION:**` for the team to confirm.
4. Link back: under **Links** in each cited note, add the new document's repo path (e.g. `docs/adr/ADR-003-idempotency-strategy.md`). Use a path, not a `[[wikilink]]`, because `docs/` is outside the vault.
5. The status is always draft or `Proposed`. Only the team accepts a decision.

## Both modes
- **Append to `brain/log.md`:**
  `- YYYY-MM-DD | brain-query | <author> (+ AI agent) | <question or document drafted> | [[note-a]], [[note-b]]`
- If the answer was useful and new, offer to save it as a note via `brain-ingest`.

## Rules
- Never present outside knowledge as if it came from the brain.
- Never cite a note you didn't read.
- Drafts go through a PR and human review like any other change (SB-5).

## Done when
- [ ] Every claim is cited to a brain note, or explicitly labelled as not from the brain
- [ ] Any drafted document has a References section citing at least one note
- [ ] `brain/log.md` has a new line for this run

## References
- [[second-brain-learning-path]] (`brain/resources/second-brain-learning-path.md`)
- [[stage-1-requirements]] (`brain/projects/stage-1-requirements.md`)
