---
title: PARA and the Team's Second Brain
type: research
author: Taneesh-Bhojawala
created: 2026-11-02
updated: 2026-11-04
tags: [para, second-brain, knowledge-management, code-method, obsidian, wikilinks, traceability, agent-skills]
requirements: [SB-1, SB-3, SB-6, SE-1, SE-5]
sources: [https://fortelabs.com/blog/para/, https://fortelabs.com/blog/basboverview/, https://obsidian.md/help/links, https://agentskills.io/home, https://agentskills.io/specification, skills/brain-ingest/SKILL.md, skills/brain-refine/SKILL.md, skills/brain-query/SKILL.md]
status: draft
---

# PARA and the Team's Second Brain

**Summary.** A second brain stores ideas and sources so the team can retrieve them when needed. PARA helps decide where information belongs, CODE describes how to put it to use, internal links connect notes to evidence, and Agent Skills capture workflows an agent can follow.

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

### Agent Skills overview

- **Structure.** Agent Skills is an open format for sharing specialised instructions. Each skill lives in a folder with a `SKILL.md` containing at least a `name`, a `description` and task instructions. The folder can also include scripts, references, templates or other supporting files.
- **Purpose.** A skill gives an agent the domain and team context to follow a procedure consistently. Teams can version the instructions, review changes and reuse the same skill across compatible tools.
- **Discovery.** The agent sees the names and descriptions of available skills so it can identify which ones might help.
- **Activation.** When a skill matches the task, the agent reads the full `SKILL.md`.
- **Execution.** The agent follows the instructions and can load referenced files or run bundled scripts as needed. This staged loading is called *progressive disclosure* and keeps detailed instructions out of context until they are relevant.

Source for the format, benefits and loading stages. [Agent Skills Overview](https://agentskills.io/home)

### Agent Skills specification

- **Folder structure.** Each skill needs a `SKILL.md`. Use optional `scripts/` for executable code, `references/` for extra guidance and `assets/` for templates or other static files.
- **Required metadata.** YAML frontmatter defines `name` and `description`. The name matches the folder, is 1–64 characters long and uses lowercase letters, digits and single internal hyphens. The description is 1–1,024 characters and explains what the skill does and when it applies. This wording helps a compatible client select the skill for a task.
- **Markdown instructions.** Write clear steps, useful input and output examples, and how to handle common failures. The specification recommends keeping `SKILL.md` under 500 lines so the core procedure is quick to load. Step-by-step instructions make the procedure more repeatable.
- **Progressive disclosure.** The client loads metadata first, reads the full `SKILL.md` when the skill activates, and follows skill-relative paths to supporting files as needed.
- **Running scripts.** Supported languages depend on the client and its environment. Python, Bash and JavaScript are common. For this project, specify the invocation and required runtime in the skill instructions when adding a script so teammates can reproduce the run.

Source for the format rules and authoring guidance. [Agent Skills specification](https://agentskills.io/specification)

### The repository's brain skills

- **Ingest.** Turn one source at a time into a linked draft in `brain/inbox/`, or add its takeaways and citation to an existing note on the same topic after confirmation. Record the run in [[log]]. [brain-ingest](../../skills/brain-ingest/SKILL.md)
- **Refine.** File inbox notes in the appropriate PARA folders, merge duplicates while preserving authors and sources, repair links and metadata, and update [[index]]. [brain-refine](../../skills/brain-refine/SKILL.md)
- **Query.** Start from the index, read relevant notes, and cite them when answering a question or drafting an SRS section or ADR. Flag gaps, disagreements and any assumptions that need team confirmation. [brain-query](../../skills/brain-query/SKILL.md)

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

### Applying Agent Skills to repository workflows

This note illustrates the handoff. Ingest adds each source to the same inbox draft and records a separate log entry. During a later refine pass, the note can move to `resources/` as reusable research and be listed in the index. A later query can cite it when drafting guidance on how the team uses its vault or writes skills (SB-3). A teammate reviews changes through the pull request (SB-5). [Repository review rules](../../AGENTS.md#3-ground-rules-apply-to-humans-and-ai)

For `local-check` and `simulate-transfer`, use the description to tell the agent when the workflow applies. Put the ordered checks and the evidence to report in the instructions, with the requirements for each workflow grounded in [[sdlc-workflow-requirements]] and [[financial-ledger-project-requirements]].

## Open questions

- How is a `SKILL.md` written so a teammate can repeat the workflow for `local-check` or `simulate-transfer`?
- Which runtimes and script commands will be available in the team's chosen client and development environment?
- What metadata, source references, requirement IDs and links help a teammate find evidence behind a requirement?
- When should we reuse a note alias through its properties instead of writing display text for each link?
- How should we keep heading links useful when we reorganise the requirements summaries?
- How should duplicate notes, unsupported claims and incorrect AI summaries be detected and reviewed?
- How does research feed into an SRS, ADR or test through traceability?

## Sources

- Tiago Forte, accessed 2026-11-02. [The PARA Method](https://fortelabs.com/blog/para/)
- Tiago Forte, accessed 2026-11-03. [Building a Second Brain: The Definitive Introductory Guide](https://fortelabs.com/blog/basboverview/)
- Obsidian Help, accessed 2026-11-03. [Internal links](https://obsidian.md/help/links)
- Agent Skills documentation, accessed 2026-11-03. [Agent Skills Overview](https://agentskills.io/home)
- Agent Skills documentation, accessed 2026-11-04. [Agent Skills specification](https://agentskills.io/specification)
- Repository skill instructions, read 2026-11-04. [brain-ingest](../../skills/brain-ingest/SKILL.md), [brain-refine](../../skills/brain-refine/SKILL.md), and [brain-query](../../skills/brain-query/SKILL.md)
- Repository context for the examples, especially sections 3 and 4. [AGENTS.md](../../AGENTS.md)

## Links
- Reading guide: [[second-brain-learning-path]]
- Active stage: [[stage-1-requirements]]
- Run history: [[log]]
