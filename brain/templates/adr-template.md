<!--
PROPOSED TEMPLATE: awaiting team review.

Copy to docs/adr/ADR-NNN-kebab-title.md using the next available number.
Replace every placeholder and remove these authoring comments before review.
Completed ADRs are project documents, so do not add the brain-note YAML schema.
Keep the status Proposed until the team accepts the decision.

This skeleton follows skills/brain-query/SKILL.md, Mode B.
Optional prompts adapt ideas from MADR 4.0.0:
https://raw.githubusercontent.com/adr/madr/4.0.0/template/adr-template.md
The research and adaptation are explained in brain/inbox/architecture-decision-records.md.
-->

# ADR-{{number}}: {{title}}

## Status

Proposed

- Date: {{date}}
- Owner: {{github-username}}
- Requirements: {{requirement-ids}}

<!--
Optional: identify decision-makers, consulted people and informed people.
Record the review link and decision date when agreement exists.
When superseded, retain this record and link to the accepted replacement.
-->

## Context

{{problem-and-required-outcomes}}

{{relevant-facts-constraints-and-assumptions}}

<!-- Identify the drivers and competing options relevant to this decision.
The following prompts can be combined into prose or removed when inapplicable.
Do not invent alternatives to fill the template. -->

**Decision drivers:** {{qualities-concerns-and-constraints}}

**Considered options:** {{reasonable-options-and-significant-trade-offs}}

## Decision

We will {{selected-approach}} because {{justification-against-the-drivers}}.

{{why-significant-alternatives-were-not-selected}}

## Consequences

{{benefits-costs-risks-and-other-effects}}

<!-- Optional: keep a proportionate check of implementation and conditions
for reassessment. Distinguish planned verification from executed evidence. -->

**Confirmation:** {{review-or-test-plan-and-expected-evidence}}

**Revisit when:** {{conditions-that-would-justify-reconsideration}}

## References

- [ADR research](../../brain/inbox/architecture-decision-records.md)
- {{decision-specific-brain-note-link}}
- {{requirement-source-and-relevant-issue-pr-or-document-links}}

<!-- Cite at least one supporting brain note under SB-3. Select research
that actually supports this decision; the general ADR note explains the method.
Use relative Markdown links from docs/adr/, where this completed document lives. -->
