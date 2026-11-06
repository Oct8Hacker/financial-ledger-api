---
title: "Architecture Decision Records"
type: research
author: Taneesh-Bhojawala
created: "2026-11-07"
updated: "2026-11-07"
tags: [architecture, decision-records, design-rationale, review]
requirements: [SE-3, SE-5, SB-3, SB-5, FR-2, FR-3]
sources:
  - https://docs.aws.amazon.com/prescriptive-guidance/latest/architectural-decision-records/adr-process.html
  - https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions
  - https://raw.githubusercontent.com/adr/madr/4.0.0/template/adr-template.md
status: draft
---

# Architecture Decision Records

**Summary:** An architectural decision record (ADR) documents a team's choice about a significant aspect of its software architecture: the problem and constraints, the chosen response, why that response fits, and its consequences for future work. Together, these records preserve the reasoning behind the system, while their review status and replacement history show which decisions the team currently follows.

## Key points

### AWS — Architectural decision record process

- **Scope and inputs:** significant choices can affect system structure, security or availability, component dependencies, published interfaces, and construction techniques such as frameworks or libraries. Functional and non-functional requirements help identify the problem and constraints the decision must address. The topic's importance to the architecture determines the need for a record.
- **Contents and purpose:** use a projectwide template to capture context, decision and consequences. Context explains the situation and constraints; the decision states the chosen response; consequences explain what that response means for the project and its deliverables. Recording the reasoning helps future teammates understand the choice before reconsidering it.
- **Decision log:** ADRs collectively form a decision log. Titles give an overview; individual records explain the choices. This log supports continuity as people and project context change.
- **Ownership and collaboration:** any teammate can propose an ADR, and others can contribute. Assign an owner to maintain and communicate it, coordinate review, and approve changes to the proposal before acceptance. Authorship does not itself establish team agreement.
- **Review outcomes:** start Proposed. AWS suggests shared reading time, followed by discussion. Rework stays Proposed, with assigned actions and another review coordinated by the owner. Rejection keeps a reason; acceptance records a timestamp, version and stakeholders.
- **Decision history:** AWS preserves accepted or rejected content. A changed decision needs a reviewed replacement; acceptance of that replacement marks the earlier ADR Superseded. Retain the earlier reasoning and replacement reference.
- **Use during development:** reviewers consult agreed ADRs and link conflicting code to the relevant decision. Code approval follows correction and peer review. ADRs also inform later design work.

### Michael Nygard — Documenting Architecture Decisions

- **Preserve motivation:** missing rationale encourages unquestioning acceptance or risky reversal. Revisit a choice by understanding its original purpose and changed circumstances.
- **Keep records manageable:** capture significant decisions as short Markdown files alongside code. Nygard recommends roughly one or two pages and readable sentences for future developers.
- **Describe competing forces:** one record centers on one decision. Context neutrally explains technical, social and project pressures; the decision states the chosen response explicitly.
- **Make the record identifiable:** use a concise title and a visible status. Proposed and accepted distinguish agreement; deprecated or superseded records preserve links to later decisions.
- **State all consequences:** include benefits, drawbacks and neutral effects. A decision's consequences can become the context for another decision, including future architectural work.
- **Preserve history:** number records sequentially without reusing numbers. Keep replaced records rather than deleting earlier reasoning.
- **Read the example critically:** the article itself demonstrates an ADR. Its experience report describes onboarding benefits and GitHub-rendered access for stakeholders; these are practitioner observations.

### MADR 4.0.0 — ADR template

- **Frame the problem:** context introduces the question, while decision drivers identify the qualities, concerns and constraints influencing the choice.
- **Expose alternatives:** list considered options and justify the selected outcome. The number of options varies with the decision.
- **Separate two comparisons:** consequences describe the selected choice's effects; option-by-option arguments explain the alternatives' benefits, drawbacks and neutral aspects.
- **Confirm implementation:** the optional Confirmation section identifies how a review or test can check adherence to the decision.
- **Clarify participation:** optional metadata records decision-makers, people consulted through discussion, and people kept informed.
- **Record follow-up:** supporting information can explain confidence, agreement, implementation timing and conditions for revisiting the choice.
- **Adapt the structure:** several fields are explicitly optional. Choose useful prompts rather than treating every placeholder as a project obligation.

## How it applies to our project

### Separate requirements, research and decisions

For **FR-3**, preserving correct balances during simultaneous transfers is a required outcome. [[database-locking]] provides research about possible mechanisms. A future ADR should explain the mechanism the team chooses and why it satisfies that outcome under our constraints.

For **FR-2**, [[idempotency-keys]] supplies research and proposed rules. A future ADR could justify how duplicate requests are coordinated with the transfer transaction, including recovery and retry trade-offs. Keep research proposals distinguishable from accepted decisions.

This note records what we learned about ADRs. Ingesting it does not approve a database, concurrency strategy or idempotency design.

### Apply the reading within our course workflow

Nygard introduces ADRs in an Agile setting. Our course's stage checkpoints also involve decisions that develop through research, review and implementation. We can apply the record structure within those checkpoints; adopting Scrum, sprints or another development method would be a separate team decision.

### Explain the forces behind a ledger choice

**Illustrative reading checklist for a future FR-3 ADR, not a chosen concurrency design:**

| Question | What the ledger team should make explicit |
|---|---|
| What outcome is required? | Simultaneous incoming and outgoing transfers must preserve correct balances under FR-3. |
| What pressures must be balanced? | Money integrity, behavior under contention, recovery responsibilities, setup effort and the team's ability to implement and explain the approach. Required outcomes remain obligations. |
| Which facts support the context? | Cite the course requirements and verified database behavior in [[database-locking]]. Identify assumptions about workload or deployment instead of inventing them. |
| What would show the consequences honestly? | Explain which operations must coordinate, what waiting or retry behavior may occur, and what tests must demonstrate for the selected approach. Check those effects against the mechanism actually chosen. |

For example, calling an approach "the easiest and safest" leaves both judgments unexplained. A useful context identifies the overlapping operations and failure risks; the rationale then explains how the selected mechanism addresses them under the team's constraints. If the approach introduces waiting or retries, acknowledge their cost alongside its integrity benefits. Neither a simpler setup nor a faster response justifies violating a required money invariant.

The choice should be stated clearly enough for a future contributor to identify which implementation follows it. The consequences should help that contributor recognize when the surrounding circumstances have changed and a replacement proposal deserves review. A research claim about a database feature is supporting evidence; the team still has to justify how its design uses that feature.

### Recognize the kinds of choices that need discussion

**Illustrative ledger examples, not selected designs or a required list of ADRs:**

| Architectural concern | Possible decision to investigate | What its rationale should address |
|---|---|---|
| Structure | Where the transaction boundary sits across transfer, balance and ledger operations | How partial failure is handled and which changes commit together |
| Qualities | A recovery approach for interrupted transfers | Which failure scenarios it covers and what recovery responsibilities remain |
| Dependencies | The database and transaction capabilities the implementation relies on | Which money-integrity and concurrency needs the choice supports |
| Interfaces | The published duplicate-request and conflict-response contract | What API clients may safely retry and which responses they must handle |
| Construction techniques | The database library or transaction-management mechanism | How it exposes the required guarantees and what limitations the team must manage |

These concerns can overlap. The team should decide the scope of each record so its problem and chosen response remain understandable. A requirement such as preventing duplicate charges supplies a goal; the ADR explains a significant design choice made to achieve it.

### Follow the repository's existing ADR rules

**SE-3** places significant decisions under `docs/adr/`. **SB-3** requires supporting brain-note citations, and **SB-5** requires PR review. These course obligations are recorded in [[sdlc-workflow-requirements]].

The repository's existing `skills/brain-query/SKILL.md`, Mode B, specifies `docs/adr/ADR-NNN-kebab-title.md` and the sections **Title, Status, Context, Decision, Consequences, References**. Drafts begin **Proposed**; only the team accepts a decision. These are local drafting instructions, separate from the AWS page's general process.

The frontmatter `status: draft` on this research note describes the note's review state. A future ADR's Proposed or Accepted status describes the decision's agreement state.

The ADR decision log and `brain/log.md` serve different purposes in this repository: the former records architectural choices and their status; the latter records brain activity. A source-ingest entry cannot establish that the team accepted an architectural choice.

### Proposed application during a concurrency decision

**Illustrative workflow for later design work, not an approved process or actual ADR:**

1. Identify the FR-3 problem and cite the project requirement and relevant locking research. The context should describe overlapping money movements and the constraints the chosen approach must satisfy.
2. Assign an owner and write a Proposed ADR. Explain the chosen approach, supporting reasoning, costs and failure-handling responsibilities. Teammates review the proposal through the required PR process.
3. If reviewers identify an unresolved retry case, keep the ADR Proposed, assign the follow-up, and schedule another review when the proposal is ready. If the team rejects the approach, preserve why. If it accepts the approach, record the decision date, version, stakeholders and approval reference rather than presenting a suggestion as accepted.
4. After acceptance, compare implementation against that ADR. If the implementation conflicts, bring it into alignment or seek agreement on a replacement decision before treating the changed approach as approved.
5. If a later decision replaces the approach, retain the earlier rationale, mark its status and replacement reference, and review affected code, tests and skill steps. Update the **SE-5** links so reviewers can follow the change.

Under this proposed approach, substantive changes to an accepted rationale belong in a new reviewed ADR. Updating the old status and replacement link preserves the decision history; it does not erase it. AWS's suggested review meeting and reading time are process examples, not additional course requirements.

Nygard's example directory is a convention from his projects. Use this repository's `docs/adr/` location and filename convention described above. His suggested length is a readability guide; preserve the reasoning and required references when adapting it.

### Follow consequences into later decisions

**Illustrative dependency:** if a future FR-2 decision adopts an expiring replay-response store, it raises questions about cleanup and safe handling of an uncertain result after expiry. [[idempotency-keys]] discusses a permanent business reference as an additional protection. Those consequences may motivate another decision or an explicitly linked part of the original decision. Confirm the accepted scope and API contract before treating either design as final.

Use **SE-5** links to follow this relationship into issues, PRs, tests, skill scenarios and brain notes. This helps a future reviewer understand why a follow-up exists and which assumptions to reassess when the parent choice changes.

### Make the reasoning useful to a future teammate

For a future FR-3 ADR, a statement such as "use database locking" leaves much unexplained. The context should identify the money movements that can overlap, the balance and ledger invariants to preserve, and the transaction assumptions. The decision should identify the selected coordination approach clearly enough to guide implementation.

Its consequences should describe the practical responsibilities created by that choice: which operations must follow the coordination rule, how the transaction handles failure, and which concurrency and recovery tests need evidence. Cite supporting research and distinguish its established facts from assumptions the team still needs to confirm. These are proposed ways to apply the article's context–decision–consequences structure to our project.

### Adapt MADR guidance within our Nygard format

**Proposed adaptation for team review:** retain the repository's existing top-level sections and use relevant MADR ideas as prompts inside them.

| Existing section | Useful prompts from this reading |
|---|---|
| Title | Name the particular decision so a teammate can recognize it. |
| Status | Start Proposed; identify the owner and date. Record agreement and replacement references when they exist. Participation details can be added when useful. |
| Context | Explain the problem, linked requirements, decision drivers and reasonable options. |
| Decision | State the selected option and the reasoning that makes it suitable; explain significant rejected alternatives. |
| Consequences | Capture benefits, costs and other effects. Add a proportionate confirmation plan and relevant conditions for reconsideration. |
| References | Cite the supporting brain research, requirement source and related work. This retains the repository's SB-3 citation requirement. |

For an FR-3 decision, a confirmation plan might identify the concurrency scenario, expected money invariants and the test that will exercise them. Keep that test marked planned until it exists and has execution evidence. The plan should explain what would demonstrate adherence to the decision; a general statement that CI passes leaves the relevant evidence unclear.

The proposed [ADR template](../templates/adr-template.md) implements this adaptation. It is a reusable document skeleton awaiting team review. Completed ADRs belong in `docs/adr/ADR-NNN-kebab-title.md`; this template's location in `brain/templates/` does not turn them into vault notes or require the brain-note YAML schema.

Its extra prompts can be removed when they do not apply. A small decision does not need an elaborate scoring exercise or an invented set of alternatives. Explain the actual choice and evidence clearly. Team review must settle whether to adopt the template and any further conventions; adding it here does not approve an architectural decision or change the drafting skill.

## Open questions

- Which ledger choices need separate ADRs, and which details can stay in an issue or implementation documentation?
- Who will own each ADR, and how will the team record agreement and the stakeholders consulted in its PR?
- Will the team adopt the proposed replacement workflow, and how should rejection reasons and superseding links be recorded consistently?
- Nygard's statements about large documents are broad practitioner judgments. How can we keep each ADR readable while preserving the evidence and references our course requires?
- Should the team adopt the proposed template, and which optional prompts are useful enough to keep consistently?

## Sources

- AWS Prescriptive Guidance, accessed 2026-11-07. [Architectural decision record process](https://docs.aws.amazon.com/prescriptive-guidance/latest/architectural-decision-records/adr-process.html). Read the full process page, including scope, contents, adoption, review and replacement guidance. The key points summarize this page; the ledger examples and proposed workflow apply Taneesh's takeaways to the repository rules and linked project research.
- Michael Nygard, 2011-11-15, accessed 2026-11-07. [Documenting Architecture Decisions](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions), including its example structure and experience report. The source-specific key points summarize this article; ledger checklists and dependency examples are proposed applications informed by the linked repository research. Linked books and further-reading articles were not ingested in this run.
- MADR maintainers, version 4.0.0, accessed 2026-11-07. [ADR template](https://raw.githubusercontent.com/adr/madr/4.0.0/template/adr-template.md). Read the complete template and its authoring guidance. The proposed local mapping and reusable template combine selected ideas with the repository's Nygard sections; they do not adopt MADR wholesale.

## Links

- Related: [[sdlc-workflow-requirements]], [[financial-ledger-project-requirements]], [[database-locking]], [[idempotency-keys]], [[stage-1-requirements]]
