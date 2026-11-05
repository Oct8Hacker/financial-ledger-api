---
title: "Writing a Software Requirements Specification"
type: research
author: Taneesh-Bhojawala
created: "2026-11-04"
updated: "2026-11-05"
tags: [srs, requirements-engineering, testability, traceability]
requirements: [SE-1, SE-5, FR-1, FR-2, FR-3, FR-5, TQ-2, TQ-4]
sources:
  - https://www.jamasoftware.com/requirements-management-guide/writing-requirements/functional-requirements-examples-and-templates/
  - https://www.jamasoftware.com/requirements-management-guide/writing-requirements/functional-vs-non-functional-requirements/
status: draft
---

# Writing a Software Requirements Specification

**Summary:** A functional requirement gives the team a behavior to implement, while non-functional requirements set required qualities and constraints. Both need clear outcomes and verification evidence, with links to their sources.

## Key points

### Jama Software — Functional Requirements Examples and Templates

- **Separate behavior from quality and constraints.** Functional requirements describe the system's responses to inputs or conditions. Non-functional requirements cover qualities such as response time and constraints such as required compatibility. A security action, such as rejecting an unauthorized request, can be specified as behavior.
- **Choose a pattern that fits the trigger.** The article introduces five Easy Approach to Requirements Syntax (EARS) patterns. Ubiquitous applies all the time, state-driven applies while a condition holds, event-driven responds when an event occurs, optional-feature applies where a feature exists, and unwanted-behavior uses an if/then condition for an adverse case. Patterns can be combined when several conditions apply.
- **Write one obligation per statement.** Keep the wording concise, define shared terms, and use a consistent verb for mandatory behavior. Give each requirement a stable, unique ID so its source and verification can be found.
- **Decide how to verify it.** State the observable result precisely enough to tell whether it was achieved. For measurable qualities, name the measure and threshold. Choose a verification method that fits the requirement, such as a test, inspection, or demonstration.
- **Keep rationale alongside the requirement.** Explain why the requirement exists separately from the obligation. Review requirements as the project changes and organize related requirements by feature or workflow so readers can find them.

### Jama Software — Functional vs. Non-Functional Requirements

- **Classify by concern.** FRs require behavior, quality requirements set acceptable properties, and constraints restrict possible solutions. A security topic can contain several kinds of obligation.
- **Consider architecture early.** Missed qualities can demand costly redesign. The comparison contrasts feature changes with properties spanning components, including performance, reliability, and security.
- **Make results observable.** A functional statement identifies a condition, subject, action, object, and applicable bound. A quality target names the measure and operating conditions.
- **Split mixed statements.** Give independently verifiable obligations separate IDs. Combining an action, a timing bound, and a mandated technology obscures ownership and evidence.
- **Connect EARS to verification.** WHERE identifies configuration, WHILE sets a precondition, WHEN supplies the stimulus, and SHALL states the expected response.
- **Plan evidence for both types.** Assign test, demonstration, inspection, or analysis. The article uses regulated-industry examples to show how omitted verification creates gaps.
- **Maintain coverage as requirements change.** Review links to source needs, design, and evidence. There is no fixed FR/NFR ratio. Identify relevant qualities and define verifiable requirements for them.

Source for this comparison. [Functional vs. Non-Functional Requirements](https://www.jamasoftware.com/requirements-management-guide/writing-requirements/functional-vs-non-functional-requirements/)

## How it applies to our project

### Write and verify a failure case

For SE-1, use **FR** for required system behavior, **NFR** for a quality or constraint, and **SK** for the required behavior of an agent skill. The course specifies `simulate-transfer` as a skill that runs a transfer workflow, exercises concurrency, and reports reconciliation. A response-time target would need an endpoint, a workload, a measurement, and a threshold agreed by the team. [[sdlc-workflow-requirements]] and [[financial-ledger-project-requirements]]

**Illustrative functional requirement.** If the sending wallet has insufficient funds for the requested transfer, the API shall reject the transfer.

**Proposed verification (TQ-4).** With a starting balance of 5,000 paise and a requested transfer of 8,000 paise, check that the API reports insufficient funds, neither wallet balance changes, and the transfer posts no debit or credit entries. Agree the exact response in the API specification and link to it from the SRS. Whether to record the attempt separately for auditing is a project decision.

### Separate concurrent-transfer behavior from performance

FR-3 requires correct balances when transfers overlap. A test that sends simultaneous requests and checks the final balances and ledger entries verifies that behavior. Its use of concurrent requests does not turn it into an NFR.

A proposed latency NFR would instead name the endpoint, percentile, threshold, workload, test data, measurement interval, and environment. For example, a transfer-latency target could be written with those fields marked TBD until agreed. The 400 ms and 1,000-request figures in the reading discussion are illustrative values, with no agreed project target behind them.

For SE-5, identify whether the evidence checks correctness or performance and link it to the corresponding requirement. A passing balance test provides correctness evidence for the exercised scenario. Measuring latency requires timing evidence under the stated conditions.

### Turn a trigger into test setup

The following is a proposed way to apply the EARS ideas to the insufficient-funds example above.

| Element | Ledger example | What the test sets up or checks |
|---|---|---|
| Configuration | An existing pair of test wallets in the same currency | Create the wallets and record their initial balances |
| Precondition | The sender has 5,000 paise | Fund it through the agreed ledger-backed mechanism |
| Stimulus | A request to transfer 8,000 paise using a new idempotency key | Send a well-formed request so insufficient funds is the condition being exercised |
| Expected response | The API rejects the transfer for insufficient funds | Check the agreed response, unchanged balances, and absence of postings for this attempted transfer |

Keep the acceptance criteria with the relevant requirement. Giving a rejection a name without specifying what the observer should see leaves the test author to guess.

### Decide which qualities need evidence

These examples are prompts for the team's SRS work. Proposed performance or recovery targets need agreement before they become requirements.

| Concern | Question for our SRS | Proposed evidence |
|---|---|---|
| Performance | At what transfer workload must an agreed latency target hold? | Timings, error counts, dataset, and environment recorded during a load test |
| Recovery | After a simulated failure midway through a transfer, what state must remain? | Fault injection and checks that partial postings or balance updates do not survive, supporting TQ-2 |
| Security behavior | Which operations require authorization, and what should happen when it is missing? | Once scope is agreed, request tests checking the response and absence of unauthorized state changes |
| Data correctness | Does each committed transfer preserve balanced postings and wallet totals? | Ledger assertions and reconciliation checks under the tested conditions, supporting FR-1, FR-3, and FR-5 |

The last two rows show why classification needs care. A requirement about rejecting a particular request or preserving a specific invariant describes behavior even when the broader concern is security or reliability. Specify the obligation first, then select its evidence.

For a performance example, keep separate statements for accepting a valid transfer and meeting an agreed latency bound. Record any required technology as a constraint with its own source or decision reference. This lets a reviewer see whether the behavior passed while a timing target failed.

### Keep the verification links useful after a change

For an illustrative FR-3 test, a sender starts with 10,000 paise and two distinct requests each attempt to transfer 8,000 paise. Proposed acceptance criteria require one successful transfer, one insufficient-funds rejection, a final sender balance of 2,000 paise, and exactly one balanced debit/credit pair. Check the recipients as well. This assumes the team confirms rejection when funds are insufficient.

If a later decision introduces an overdraft facility, review this test, the insufficient-funds response contract, and the linked concurrency design together. A stable requirement ID helps locate them, but the team still needs to update and review the affected artifacts. A matrix entry should identify the evidence and its current status, including planned tests that have not run yet.

### Connect the documents and track open decisions

- **SRS, ADR, and API specification.** The SRS states the required outcome for FR-3, such as preserving correct balances when transfers overlap. An ADR records the reasoning behind the chosen concurrency strategy. The API specification details the request and response contract. Cross-reference the relevant requirement ID where a document elaborates on it.
- **TBDs.** For FR-2, state the confirmed obligation to handle repeated requests safely. Keep the key expiry visible as an open decision until agreed. Work that depends on a specific retention window needs that decision before it can be finalized. [[idempotency-keys]]
- **Traceability.** SE-5 calls for a chain from requirement to issue, PR, test, skill, and brain note. A proposed ID such as `TC-FR-3-01` can identify a planned concurrent-transfer test. Mark it as planned until the test exists, and link its implementation when available. Related ADRs or API operations can be cross-referenced to help assess the impact of changes.

## Open questions

- What exact API error and status should represent insufficient funds? Should the rejected attempt have a separate audit record?
- What idempotency-key lifetime and measurable performance targets will the team agree on?
- The article generalizes about FR/NFR rework costs and when their tests run. Actual cost and timing depend on the requirement. What early evidence can our team collect for each quality target?

## Sources

- Jama Software, accessed 2026-11-04. [Functional Requirements Examples and Templates](https://www.jamasoftware.com/requirements-management-guide/writing-requirements/functional-requirements-examples-and-templates/)
- Mario Maldari, Jama Software, accessed 2026-11-05. [Functional vs. Non-Functional Requirements](https://www.jamasoftware.com/requirements-management-guide/writing-requirements/functional-vs-non-functional-requirements/)

## Links

- Related: [[stage-1-requirements]], [[financial-ledger-project-requirements]], [[sdlc-workflow-requirements]], [[idempotency-keys]]
