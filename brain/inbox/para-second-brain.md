---
title: PARA and the Team's Second Brain
type: research
author: Taneesh-Bhojawala
created: 2026-11-02
updated: 2026-11-03
tags: [para, second-brain, knowledge-management, code-method, obsidian, wikilinks, traceability]
requirements: [SB-1, SB-3, SB-6, SE-1, SE-5]
sources: [https://fortelabs.com/blog/para/, https://fortelabs.com/blog/basboverview/, https://obsidian.md/help/links]
status: draft
---

# PARA and the Team's Second Brain

**Summary.** A second brain stores ideas and sources so the team can retrieve them when needed. PARA helps decide where information belongs, CODE describes how to put it to use, and internal links connect the notes and evidence.

## Key points

### PARA

- **Projects:** active, short-term efforts with a specific outcome that can be completed.
- **Areas:** responsibilities needing ongoing attention, without a final completion point.
- **Resources:** reference material about subjects we are interested in or learning about.
- **Archive:** inactive material from the other three categories, retained for possible future use.
- **Actionability:** organise material around current goals and projects so the information needed for the work is easy to locate.
- **Make progress visible:** turn broad responsibilities into finishable projects to understand commitments and recognise progress.
- **Keep organisation lightweight:** maintaining the system should save time and support useful work.

Source for the categories and actionability. [The PARA Method](https://fortelabs.com/blog/para/)

### CODE

- **Capture.** Save selected ideas and useful passages alongside their sources. Forte suggests using resonance as a quick signal that an idea connects to something you care about or want to explore.
- **Organize.** File notes according to how you might use them. Start by considering an active project, then an area of responsibility or a resource topic. Use the PARA categories above to decide where each note fits.
- **Distill.** Make the takeaway easy to find when you return. Progressive summarization adds layers of detail over time. Improve a note in small passes as you revisit it, keeping a short overview and enough context to check what it means.
- **Express.** Put the material to work in a document, decision or other output. Forte calls reusable pieces of work, such as research findings or draft sections, *Intermediate Packets*. Share early drafts to get feedback, then revise and reuse the useful pieces.

Source for the four steps and Intermediate Packets. [Building a Second Brain](https://fortelabs.com/blog/basboverview/)

### Obsidian internal links

- **Link to a note.** Put its name inside double square brackets, for example `[[sdlc-workflow-requirements]]`. Obsidian also supports Markdown links.
- **Jump to a heading.** Put `#` and the heading text after the note name, as in `[[sdlc-workflow-requirements#Key points]]`.
- **Choose display text.** Put `|` and a label after the target, as in `[[sdlc-workflow-requirements|SDLC requirements]]`. The label changes what readers see while the target remains the same.
- **Link to a smaller passage.** Obsidian supports `#^block-id` for a specific block such as a paragraph. This form depends on Obsidian.
- **Link to an attachment.** Include the extension for a non-Markdown file. Obsidian can also update internal links when a file is renamed, depending on its settings.

Source for the link syntax and behaviour. [Obsidian Help on internal links](https://obsidian.md/help/links)

## How it applies to our project

### Applying PARA to the vault

These examples apply PARA to the ledger repository. [Repository folder conventions](../../AGENTS.md)

| Category | Example for this repository |
|---|---|
| Project | Completing the Stage 1 requirements deliverables in [[stage-1-requirements]] |
| Area | The team's ongoing responsibility for documentation quality |
| Resource | Reusable research on PARA, testing or ledger concepts |
| Archive | A completed stage's project note, kept for reference |

- **SB-1.** Link this research to the learning path and Stage 1 work so a teammate can find it from related notes.
- **SB-3.** A future skill or ADR that explains how we organise knowledge can cite this research as background.
- **SB-6.** This draft records Taneesh-Bhojawala's research contribution, with AI assistance recorded in [[log]]. Human review is still pending.
- Break an ongoing responsibility into a project with a clear outcome and concrete tasks. Completing this research note involves reading the sources, recording takeaways, checking the draft and obtaining teammate review.

### Applying CODE to transfer-retry research

| Step | Example for transfer retries |
|---|---|
| Capture | Record the assignment’s requirement that a repeated transfer request must avoid a second charge. Keep the source and page reference for FR-2. Relevant constraints merit capture even when they are unsurprising. |
| Organize | Start the research note in `brain/inbox/` and link it to the ledger requirements and Stage 1 work. When the team sorts the inbox, it can file the reusable research under `resources/`. |
| Distill | Summarise the required behaviour in a few lines. Keep the original PDF available for checking the wording and mark questions such as key lifetime as design decisions still to make. |
| Express | Draft a testable SRS requirement for transfer retries. Later, link it to the test that verifies a repeated request causes one transfer. Record the reasoning behind any significant design choice in an ADR. |

The assignment supplies the requirements for this example. SE-1 and SE-5 connect the research workflow to the SRS and traceability. [[financial-ledger-project-requirements]] and [[sdlc-workflow-requirements]]

### Linking to requirement evidence

Use the filename stem in wikilinks between repository notes. A note that supports SB-1 can point directly to [[sdlc-workflow-requirements#Second Brain requirements (page 1, section 1)|Second Brain requirements]], where the reader can follow the citation to the PDF. Linking to the relevant section supports SE-5 by making the evidence easier to find during review. [Repository note rules](../../AGENTS.md)

The local validator checks that the named note exists. A reviewer should also check that a heading link lands at the intended section. [Brain validator](../../scripts/validate_brain.py)

## Open questions

Further reading will cover the repository workflow and the Agent Skills format.

- How do `brain-ingest`, `brain-refine` and `brain-query` work together to maintain the vault, and where does a human review the result?
- How is a `SKILL.md` written so a teammate can repeat the workflow for `local-check` or `simulate-transfer`?
- What are `inbox/`, `index.md` and `log.md` for in our workflow?
- What metadata, source references, requirement IDs and links help a teammate find evidence behind a requirement?
- When should we reuse a note alias through its properties instead of writing display text for each link?
- How should we keep heading links useful when we reorganise the requirements summaries?
- How should duplicate notes, unsupported claims and incorrect AI summaries be detected and reviewed?
- How does research feed into an SRS, ADR or test through traceability?

## Sources

- Tiago Forte, accessed 2026-11-02. [The PARA Method](https://fortelabs.com/blog/para/)
- Tiago Forte, accessed 2026-11-03. [Building a Second Brain: The Definitive Introductory Guide](https://fortelabs.com/blog/basboverview/)
- Obsidian Help, accessed 2026-11-03. [Internal links](https://obsidian.md/help/links)
- Repository context for the examples, especially sections 3 and 4. [AGENTS.md](../../AGENTS.md)

## Links
- Reading guide: [[second-brain-learning-path]]
- Active stage: [[stage-1-requirements]]
- Run history: [[log]]
