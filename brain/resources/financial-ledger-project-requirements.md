---
title: Financial Ledger Project Requirements
type: research
author: Taneesh-Bhojawala
created: 2026-11-02
updated: 2026-11-02
tags: [assignment, financial-ledger, requirements, testing, source-summary]
requirements: [FR-1, FR-2, FR-3, FR-4, FR-5, TQ-1, TQ-2, TQ-3, TQ-4, TQ-5, TQ-6]
sources: [brain/resources/Project_2_Financial_Ledger.pdf]
status: draft
---

# Financial Ledger Project Requirements

**Summary:** The project statement requires a REST API for wallets and transfers backed by an auditable, tamper-evident double-entry ledger. It defines FR-1 to FR-5, product testing requirements and the simulate-transfer workflow; this note preserves those obligations without choosing the implementation stack.

## Key points
- **FR-1:** create users with distinct currency wallets; every wallet balance must be backed by balanced double-entry ledger records.
- **FR-2:** transfers require a header idempotency key so repeated requests do not charge twice.
- **FR-3:** simultaneous incoming and outgoing transfers must preserve correct balances without races.
- **FR-4:** recorded ledger entries cannot be edited or deleted; corrections and cancellations use explicit reversal transactions.
- **FR-5:** an administrative reconciliation endpoint must compare credits with debits and stored balances with ledger-derived balances.
- Demonstrate the system through `simulate-transfer` and through unit, integration, end-to-end, negative and concurrency tests.
- SQLite is strongly encouraged for low setup overhead, but the PDF does not mandate it. The team must record the stack decision separately.

## How it applies to our project

### Requirement locations

- **FR-1 to FR-4:** page 1, section 2.
- **FR-5:** page 2, continuation of section 2.
- **simulate-transfer:** page 2, section 3.
- **TQ-1 to TQ-6 and security testing:** page 2, section 4.
- **Database recommendations:** page 2, section 5.

### Product testing obligations

| ID | Required evidence |
|---|---|
| TQ-1 | Unit tests for accounting calculations, ledger balance assertions and idempotency-key hashing. |
| TQ-2 | Integration tests for database transactions and rollback after a simulated transfer failure. |
| TQ-3 | End-to-end coverage of each functional requirement, FR-1 through FR-5. |
| TQ-4 | Negative tests for negative-balance attempts, insufficient funds, invalid idempotency payloads, malformed IDs and simultaneous transfers. |
| TQ-5 | CI tests use an isolated test database on every push. |
| TQ-6 | Tests establish exact monetary representation using integer minor units or exact decimals, avoiding floating-point rounding errors. |

The separate security-testing paragraph also requires validation of all API parameters and prevention of negative transfer amounts. The PDF supplies no separate security requirement ID; this note does not invent one.

### Required simulate-transfer sequence

1. Create two test wallets.
2. Record their starting balances.
3. Perform a transfer with an idempotency key.
4. Send two concurrent transfer requests to exercise race prevention.
5. Call reconciliation and report the resulting balances and consistency outcome.

### Mandatory outcomes versus implementation choices

- Tamper evidence is part of the project description, but the PDF does not prescribe a hash-chain algorithm or a separate verification endpoint. Those would be design choices to justify in an ADR.
- SQLite, WAL mode and database transaction locks are suggested implementation approaches. The source does not establish a particular language, framework or final database choice.
- A header idempotency key is required; key lifetime, scope, conflict response codes and the exact header spelling need to be specified by the team.
- Exact decimals are permitted alongside integer minor units. Choosing only minor units is a team decision, not the only option allowed by TQ-6.
- Link SRS requirements and later implementation/test work back to this note and the PDF. The shared process and review obligations are in [[sdlc-workflow-requirements]].

## Open questions
- How will wallets receive initial funds while preserving double entry? The PDF does not specify a deposit endpoint or funding-account design.
- What is the precise interpretation of distinct currency wallets, and how will supported currencies and cross-currency requests be handled?
- What idempotency lifetime, scope and payload-conflict behaviour should the SRS define?
- How will administrative access, reversal rules, tamper evidence and reconciliation responses be designed?
- Which stack and concurrency strategy will the team accept through an ADR?

These are gaps to resolve in the SRS/design, not permission to silently add requirements to the assignment.

## Sources
- [Financial Ledger Project PDF](../resources/Project_2_Financial_Ledger.pdf), both pages, ingested 2026-11-02. The repository copy is byte-identical to the supplied document.

## Links
- Shared process requirements: [[sdlc-workflow-requirements]]
- Active stage: [[stage-1-requirements]]
