---
title: Internal Links in Obsidian
type: research
author: Taneesh-Bhojawala
created: 2026-11-03
updated: 2026-11-03
tags: [obsidian, wikilinks, traceability]
requirements: [SB-1, SE-5]
sources: [https://obsidian.md/help/links]
status: draft
---

# Internal Links in Obsidian

**Summary.** Internal links connect a note to related material in the vault. A wikilink can open a whole note, jump to a section or show a short display label that fits the surrounding text.

## Key points

- **Link to a note.** Put its name inside double square brackets, for example `[[sdlc-workflow-requirements]]`. Obsidian also supports Markdown links.
- **Jump to a heading.** Put `#` and the heading text after the note name, as in `[[sdlc-workflow-requirements#Key points]]`.
- **Choose display text.** Put `|` and a label after the target, as in `[[sdlc-workflow-requirements|SDLC requirements]]`. The label changes what readers see while the target remains the same.
- **Link to a smaller passage.** Obsidian supports `#^block-id` for a specific block such as a paragraph. This form depends on Obsidian.
- **Link to an attachment.** Include the extension for a non-Markdown file. Obsidian can also update internal links when a file is renamed, depending on its settings.

## How it applies to our project

**SB-1** asks us to connect notes and their requirements. Use the filename stem in a wikilink as specified by [AGENTS.md](../../AGENTS.md). When a note supports SB-1, it can point the reader directly to [[sdlc-workflow-requirements#Second Brain requirements (page 1, section 1)|Second Brain requirements]]. A teammate can follow that link and then open the PDF cited in the requirements note.

**SE-5** connects requirements to issues, PRs, tests, skills and brain notes. Linking the relevant section makes the requirement easier to locate during review. The local validator checks that the named note exists. Readers should also check that a heading link lands at the intended section.

## Open questions

- When should we reuse a note alias through its properties instead of writing display text for each link?
- How should we keep links to specific headings useful when the requirements summaries are reorganised?

## Sources

- Obsidian Help, [Internal links](https://obsidian.md/help/links), accessed 2026-11-03.
- Repository context for required wikilinks and validation. [AGENTS.md](../../AGENTS.md) and [brain validator](../../scripts/validate_brain.py)

## Links

- Existing reading guide. [[second-brain-learning-path]]
- Using research in project work. [[second-brain-code-method]]
- Current requirements work. [[stage-1-requirements]]
