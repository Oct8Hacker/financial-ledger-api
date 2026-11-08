---
title: "Requirements Traceability Matrix"
type: research
author: Taneesh-Bhojawala
created: "2026-11-05"
updated: "2026-11-05"
tags: [requirements-engineering, traceability, verification, change-management]
requirements: [SE-1, SE-3, SE-5, SB-5, FR-2, FR-3]
sources:
  - https://www.jamasoftware.com/requirements-management-guide/requirements-traceability/traceability-matrix/
  - https://www.jamasoftware.com/requirements-management-guide/requirements-traceability/how-to-create-and-use-a-requirements-traceability-matrix/
status: draft
---

# Requirements Traceability Matrix

**Summary:** A requirements traceability matrix (RTM) connects requirements to their origins, design, implementation and verification. Maintained links help reviewers investigate gaps and assess changes throughout development.

## Key points

### Jama Software — What is a Traceability Matrix?

- **Forward traceability:** follow a requirement to its design, code and verification activities.
- **Backward traceability:** follow an artifact back to the requirement or need that justifies it. Bidirectional traceability supports both checks.
- **Horizontal traceability:** record dependencies between requirements or components at the same level, so changes do not silently break another component's assumptions.
- **Useful fields:** stable requirement ID, description, source, design and implementation references, verification references, execution status and defects. Include risk-control links where relevant. One requirement can need several verification activities.
- **Build incrementally:** identify a reviewed requirement revision, assign IDs and meaningful relationship types, map artifacts, investigate gaps in both directions, and maintain the links as work changes.
- **Keep evidence distinguishable:** test, inspection, analysis and demonstration are verification methods. A reference to an activity and its recorded outcome answer different questions.
- **Maintainability matters:** unclear ownership, stale links and conflicting copies weaken an RTM. Start with manageable relationships; consider automation as maintenance grows. Tool selection should consider history, approvals, change impact and integration.

### Jama Software — How to Create and Use an RTM

- **Gather and identify:** collect functional and non-functional requirements from agreed sources and give each a unique ID.
- **Define the scope:** decide which artifact relationships the matrix must capture before choosing its columns.
- **Build a readable structure:** begin with requirement ID, description, test references and status; extend it for the team's needs.
- **Map verification:** a requirement may link to several tests. Record execution outcomes as testing proceeds, and use failures to direct investigation.
- **Review both directions:** check requirements for missing verification links and examine artifacts without requirement links.
- **Maintain continuously:** update the matrix alongside changes throughout development rather than reconstructing it at milestones.
- **Choose proportionate tooling:** testing-tool integration can reduce manual updates. Regulatory references belong where applicable; vendor automation recommendations need evaluation for the team's situation.

## How it applies to our project

### Relationship to the SRS

The course lists an SRS under **SE-1** and traceability under **SE-5**, whose chain is requirement → issue → PR → test → skill → brain note. See [[sdlc-workflow-requirements]].

**Draft suggestion:** keep the eventual matrix as a separate document under `docs/`, referenced by the SRS. Record the requirements and their IDs in the SRS, and update their links as design, implementation and testing develop. The team must approve the matrix's filename and structure. This research note is preparation for that deliverable.

Keeping this research separate from [[srs-writing]] makes it easier to use during ADR work, code review and testing as well as requirements writing. Existing traceability guidance in that note remains useful context.

### Proposed columns for the SE-5 chain

**Draft suggestion, not an approved matrix schema:** cover the course's whole chain and keep rationale distinct from research. Column order need not copy the chain's order, provided the relationships are clear.

| Field | Example or intended content |
|---|---|
| Requirement ID, description and source | FR-3: safe concurrent transfers on the same wallet; exact source and SRS revision. Locking is a candidate design approach. |
| Issue | Actual GitHub issue that tracks the work; mark uncreated work as planned. |
| PR and implementation | Actual PR and relevant code references at the reviewed revision. |
| Design / ADR | Accepted concurrency decision under `docs/adr/`, once available. An ADR records the decision and rationale. |
| Brain note | [[database-locking]] supplies research context; it is a different artifact from the ADR. |
| Agent skill | Relevant concurrency scenario in `simulate-transfer`, with a version or revision reference. |
| Test case | Each concrete test ID, expected outcome and implementation reference when available. |
| Execution and evidence | Result for that test and run, tested commit, environment, report or log; linked defect for a failure. |

Do not put invented issue numbers, PR numbers or CI runs into a real matrix. Proposed test IDs below are explicitly examples, not evidence that these artifacts exist.

### Preserve each test's result

**Illustrative plan only:** use separate rows or a linked execution table when several tests support FR-3. This keeps a passing test from hiding a failure or a test that has not run.

| Requirement | Proposed test ID | Scenario | Result | Evidence |
|---|---|---|---|---|
| FR-3 | TC-FR-3-01 | Competing outgoing transfers cannot overspend the same wallet. | NOT_RUN | None yet |
| FR-3 | TC-FR-3-02 | Overlapping incoming and outgoing transfers preserve exact balances and ledger sums. | NOT_RUN | None yet |

For executed checks, distinguish `PASS`, `FAIL`, `NOT_RUN`, and blocked execution as appropriate. Any summary for FR-3 needs an agreed aggregation rule and complete planned coverage; one passing test cannot establish that the whole requirement is satisfied. Retain earlier runs as history rather than presenting their evidence as proof for a later revision.

### Proposed maintenance responsibility

The team still needs to assign a matrix maintainer. A workable proposal is that the person changing a requirement identifies affected links, contributors update the artifacts they own and their matrix references, and the PR reviewer checks alignment under **SB-5**. This does not require new Product Owner or QA roles.

A baseline preserves an approved revision for comparison. Requirement wording and matrix links can evolve through reviewed changes while IDs retain their identity. Existing PR review can carry the impact assessment; neither this article nor our current course guidance establishes a separate matrix-locking or approval-board process.

Keep initial trace links while research and requirements are drafts, with their status visible. Once requirements are agreed, record the reviewed revision. A draft requirement's uncertainty should be recorded rather than delaying all mapping.

Updating a requirement tag does not itself regenerate the matrix. The current repository scripts and workflows have no RTM generation or synchronization mechanism. For now, matrix updates would be explicit document edits. The team may later agree on a tagging convention or automation; `[Implements FR-X]` is not currently a required syntax.

### Illustrative mapping for FR-2

**Proposed example only:** the identifiers below are planned test names, not existing tests or results. Idempotent transfers are **FR-2**; **FR-3** concerns safe concurrent transfers.

| Part of a future FR-2 row | What to record |
|---|---|
| Origin | Exact project-statement location and the corresponding SRS requirement revision. |
| Work and rationale | Actual issue and PR; the accepted idempotency ADR explains the chosen approach. Link the implementation separately. |
| Verification plan | `TC-FR-2-01`: original transfer; `TC-FR-2-02`: replay after completion; `TC-FR-2-03`: changed payload with the same key; `TC-FR-2-04`: overlapping duplicate requests. |
| Skill and knowledge | Relevant `simulate-transfer` scenario and [[idempotency-keys]]. |
| Execution | `NOT_RUN` until executed; later record each outcome, tested commit, environment and evidence reference. |

For the replay scenario, propose wallets containing 10,000 and 2,000 paise and a transfer of 3,000 paise. After the original request and its completed duplicate, expect 7,000 and 5,000 paise and one transfer's debit/credit pair. Check the agreed response replay contract too. Changed-payload and in-progress requests need their own assertions; they are different cases from a completed retry.

Do not assume an expired key must be rejected. The existing idempotency research discusses a 24-hour retention choice and a permanent business reference; confirm the accepted ADR and API contract before defining expiry tests.

### Review gaps and changes carefully

A missing test link means the mapping needs investigation: the test might be absent, unlinked, insufficient, or still planned. An unlinked code module may support a justified technical constraint that has not yet been documented. Review the reason before declaring failure or scope creep.

If key retention changes, inspect the FR-2 row, related expiry and business-reference rules, API documentation, storage cleanup, ADR rationale, skill scenarios and tests. Review indirect dependencies as well. Reassess previous results and rerun the affected checks before treating their evidence as current.

A linked test shows intended coverage; review its assertions for adequacy. A passing result supports the scenario and revision actually exercised. Record failures and blocked checks honestly. CI evidence can expire, so agree how important reports will be retained; a CI URL alone does not guarantee permanent evidence or complete correctness.

## Open questions

- What matrix structure and maintainer will the team agree on, including all links required by SE-5?
- Where will execution evidence be retained, and how will superseded results be distinguished from results for the current revision?
- The article sometimes equates missing links with missing testing and presents strong compliance claims. We should investigate missing links and review evidence before drawing those conclusions. Its medical-device examples and commercial tooling recommendations do not create requirements for our coursework project.
- The creation article asks for finalized requirements before mapping, while also recommending continuous maintenance. Our proposed approach records draft links early and distinguishes them from an agreed baseline. What review point should establish that baseline?
- The creation article says specialized software ensures accuracy and prevents version-control problems. Automation still needs validation and human review; it cannot guarantee correct mappings or adequate tests.

## Sources

- Jama Software, accessed 2026-11-05. [What is a Traceability Matrix? A Guide to Requirements Traceability](https://www.jamasoftware.com/requirements-management-guide/requirements-traceability/traceability-matrix/). The current chapter URL was used for the supplied legacy link.
- Jama Software, accessed 2026-11-05. [How to Create and Use a Requirements Traceability Matrix (RTM)](https://www.jamasoftware.com/requirements-management-guide/requirements-traceability/how-to-create-and-use-a-requirements-traceability-matrix/), creation steps, best practices and banking-login example. Key-point subsections distinguish the two sources; proposed ledger columns, tests and responsibilities adapt Taneesh's takeaways to the repository and are not approved project decisions.

## Links

- Related: [[srs-writing]], [[sdlc-workflow-requirements]], [[financial-ledger-project-requirements]], [[idempotency-keys]], [[database-locking]], [[stage-1-requirements]]
