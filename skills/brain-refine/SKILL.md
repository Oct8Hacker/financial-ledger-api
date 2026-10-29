---
name: brain-refine
description: Tidy the team's second brain. Moves notes from brain/inbox/ into the right PARA folder, merges duplicate notes, fixes broken or missing wikilinks and frontmatter, and updates brain/index.md. Use when someone says "refine the brain", "clean up the inbox", "fix the links", or before a stage submission.
---

# brain-refine

Keep the vault organised, connected and valid. Run it after a batch of ingests and always before a stage submission.

## Inputs
- **Author:** the GitHub username of the team member running it.
- *Optional:* a scope, such as "inbox only" or "fix links only". The default is a full refine.

## Steps
1. **Read `AGENTS.md` §4** and `brain/index.md`.
2. **Sort the inbox.** For each note in `brain/inbox/`, choose a destination:

   | If the note is about… | Move to |
   |---|---|
   | Work with a deadline (a stage, a deliverable) | `projects/` |
   | An ongoing responsibility (code review, CI health, security) | `areas/` |
   | Reference knowledge (a concept, a research summary, a tool) | `resources/` |
   | Something no longer active | `archive/` |
   | AI sessions and meetings | `resources/` (they are records), unless tied to an active project |

   If you're unsure, leave it in the inbox and list it in the report with your suggestion.
3. **Merge duplicates.** When two notes cover the same topic:
   - Keep the clearer filename and merge all key points and sources into it.
   - Keep both authors (`author: alice, bob`) and set `updated` to today.
   - Delete the duplicate **only after** updating every `[[link]]` that pointed to it.
4. **Fix links.**
   - Find every `[[wikilink]]` whose target note doesn't exist. Fix it, or list it if the target is still to be written.
   - Every note except `index` and `log` must link to at least one other note. Add sensible links where missing.
5. **Fix frontmatter.** Check every note has all fields from `AGENTS.md` §4.2. Fill in what can be inferred and list what can't (e.g. a missing author).
6. **Update `brain/index.md`.** Add every note to the right section with a one-line description, and move entries for notes now in `archive/` to the index's **Archive** section.
7. **Append to `brain/log.md`:**
   `- YYYY-MM-DD | brain-refine | <author> (+ AI agent) | Moved N, merged N, fixed N links | [[note-a]], [[note-b]]`
8. **Report** the moves, merges, link fixes and open issues, and remind the user to open a PR (SB-5).

## Rules
- **Never delete content.** Merging is allowed; dropping information is not.
- Moving files must not break links. Obsidian wikilinks use the filename, so keep filenames unchanged when moving.
- Don't rewrite another member's note in a different style. Fix structure, not voice.

## Done when
- [ ] `brain/inbox/` is empty, or every remaining note is listed with a reason
- [ ] There are no broken wikilinks, and no notes without links
- [ ] Every note has valid frontmatter
- [ ] `brain/index.md` lists every active note
- [ ] `brain/log.md` has a new line for this run

## References
- [[second-brain-learning-path]] (`brain/resources/second-brain-learning-path.md`)
