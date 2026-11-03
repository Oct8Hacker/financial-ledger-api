---
title: Building a Second Brain with the CODE Method
type: research
author: Taneesh-Bhojawala
created: 2026-11-03
updated: 2026-11-03
tags: [topic-18, second-brain, code-method, knowledge-management]
requirements: [SB-1, SB-6, SE-1, SE-5]
sources: [https://fortelabs.com/blog/basboverview/]
status: draft
---

# Building a Second Brain with the CODE Method

**Summary.** A second brain is a digital place to keep ideas and retrieve them when they can support your work. CODE describes how to turn that material into useful output through Capture, Organize, Distill and Express.

## Key points

- **Capture.** Save selected ideas and useful passages alongside their sources. Forte suggests using resonance as a quick signal that an idea connects to something you care about or want to explore.
- **Organize.** File notes according to how you might use them. Start by considering an active project, then an area of responsibility or a resource topic. The PARA categories are explained in [[para-second-brain]].
- **Distill.** Make the takeaway easy to find when you return. Progressive summarization adds layers of detail over time. Improve a note in small passes as you revisit it, keeping a short overview and enough context to check what it means.
- **Express.** Put the material to work in a document, decision or other output. Forte calls reusable pieces of work, such as research findings or draft sections, *Intermediate Packets*. Share early drafts to get feedback, then revise and reuse the useful pieces.

## How it applies to our project

The table applies CODE to an SRS research task for the Financial Ledger API. The assignment supplies the requirements. Forte’s article supplies the method for working with information.

| Step | Example for transfer retries |
|---|---|
| Capture | Record the assignment’s requirement that a repeated transfer request must avoid a second charge. Keep the source and page reference for FR-2. Relevant constraints merit capture even when they are unsurprising. |
| Organize | Start the research note in `brain/inbox/` and link it to the ledger requirements and Stage 1 work. When the team sorts the inbox, it can file the reusable research under `resources/`. |
| Distill | Summarise the required behaviour in a few lines. Keep the original PDF available for checking the wording and mark questions such as key lifetime as design decisions still to make. |
| Express | Draft a testable SRS requirement for transfer retries. Later, link it to the test that verifies a repeated request causes one transfer. Record the reasoning behind any significant design choice in an ADR. |

The team’s link and contribution rules are described in [[sdlc-workflow-requirements]] under SB-1 and SB-6. SE-1 and SE-5 connect this workflow to the SRS and traceability. The project-specific FR-2 wording is summarised in [[financial-ledger-project-requirements]].

## Open questions

- How should the team use wikilinks and note properties to find the evidence behind a requirement?
- How do the three brain skills divide up capture, organisation and reuse, and where does a human review the result?
- How should a `SKILL.md` capture that workflow so another team member can repeat it?

## Sources

- Tiago Forte, [Building a Second Brain: The Definitive Introductory Guide](https://fortelabs.com/blog/basboverview/), accessed 2026-11-03.
- Repository context for the example and workflow. [AGENTS.md](../../AGENTS.md)

## Links

- Organising method in more detail. [[para-second-brain]]
- Current requirements work. [[stage-1-requirements]]
