---
name: brain-ingest
description: Add new material (an article, PDF, video, documentation page, meeting, or AI session) to the team's second brain as a summarised, linked note in brain/inbox/. Use when a team member says "ingest", "add this to the brain", "make a note of this", or shares a source they studied for the Financial Ledger project.
---

# brain-ingest

Turn one source into one well-formed note in `brain/inbox/` and record the run in `brain/log.md`.

## Inputs
- **Source:** a URL, file path, pasted text, or a description of a meeting or AI session.
- **Author:** the GitHub username of the team member asking. Ask if it isn't given. Never leave it blank.
- *Optional:* the requirement IDs it relates to (FR-x, NFR-x, SK-x, TQ-x).

## Steps
1. **Read `AGENTS.md` §4** (note rules) and `brain/index.md` (what already exists).
2. **Check for duplicates.** Search `brain/` for notes on the same topic (filenames, titles, tags).
   - If a matching note exists, **do not create a new one.** Tell the user which note exists and offer to add the new source to it instead. Stop here unless they confirm. If they do, update that note in place (add the source and key points, set `updated` to today) and skip to step 7.
3. **Read the source.** If you cannot access it, say so and stop. Never summarise from the title alone.
4. **Pick the template.**
   - Meeting → `brain/templates/meeting-note.md`
   - AI session → `brain/templates/ai-session.md`, filename `ai-session-YYYY-MM-DD-topic.md`
   - Anything else → `brain/templates/research-note.md`
5. **Write the note** at `brain/inbox/<kebab-case-title>.md`:
   - Replace every `{{...}}` placeholder from the template, and give it a human-readable `title`.
   - Fill in **all** frontmatter fields (see `AGENTS.md` §4.2). `type` comes from the template, `status: draft`, and today's date for `created` and `updated`.
   - **Summary** in your own words (1–2 sentences).
   - **Key points**: 3–7 bullets. Short quotes only, in quotation marks.
   - **How it applies to our project**: tie it to concrete requirement IDs and say what to do or avoid.
   - **Sources**: the real source(s). Never invent one.
6. **Link it (SB-1).** Add `[[wikilinks]]` to at least one existing related note. If no related note exists yet, link to the relevant project note (e.g. `[[stage-1-requirements]]`).
7. **Append to `brain/log.md`:**
   `- YYYY-MM-DD | brain-ingest | <author> (+ AI agent) | Ingested "<source title>" | [[new-note]]`
8. **Report** to the user: the file created, a 2-line summary, its links, and a reminder to open a PR for it (SB-5).

## Rules
- One source → one note. Several sources → run the skill once per source.
- Never edit notes outside `inbox/` and `log.md`, except for an existing note the user confirmed in step 2. Sorting is `brain-refine`'s job.
- Never put secrets or personal data in a note.
- If a claim in the source looks wrong or outdated, keep it but flag it under **Open questions**.

## Done when
- [ ] The note exists in `brain/inbox/` with complete, valid frontmatter
- [ ] It links to at least one other note
- [ ] `brain/log.md` has a new line for this run

## References
- [[second-brain-learning-path]] (`brain/resources/second-brain-learning-path.md`)
