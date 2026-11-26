---
title: Immutable ledger and reversals
type: research
author: OmAghera
created: 2026-11-03
updated: 2026-11-26
tags: [ledger, reversals, audit-trail]
requirements: [FR-4]
sources:
  - https://docs.tigerbeetle.com/coding/recipes/correcting-transfers/
  - https://sqlite.org/lang_createtrigger.html
  - https://sqlite.org/omitted.html
  - https://www.postgresql.org/docs/current/ddl-priv.html
  - https://www.postgresql.org/docs/current/sql-truncate.html
status: draft
---

# Immutable ledger and reversals

**Summary:** Once a transfer is posted, its entries stay in the ledger. A correction adds a new transfer linked to the original so a reviewer can reconstruct what happened and when.

## Key points

- Deleting a mistaken transfer could restore the balances, but it would erase evidence that the money moved and was later returned.
- A full reversal posts the original amount in the same currency with the debit and credit directions swapped. The original and the reversal each balance independently.
- TigerBeetle also describes partial corrections. Our v1 draft proposes a narrower rule: an admin can reverse an original transfer in full at most once, and a reversal cannot itself be reversed.

## How it applies to our project

**Proposed customer and admin workflow.** A customer can report a mistaken transfer by giving the admin its original transfer ID and explaining what happened. The report leaves both balances unchanged. The admin reviews the request and, if justified, authorizes a full reversal. Before posting, the system checks that the original is eligible and that the reversal satisfies the balance rules. If the admin declines or a check fails, no reversal entries are posted.

**Successful reversal.** A starts with ₹100 and B with ₹0. A mistakenly sends B ₹30. On the operator’s books the transfer debits A and credits B, leaving A with ₹70 and B with ₹30. A full reversal debits B ₹30 and credits A ₹30, restoring A to ₹100 and B to ₹0. Both postings of the reversal must succeed together. The reversal points to the original transfer ID; the original entries remain unchanged.

**Insufficient funds — proposed policy.** Suppose B spends ₹20 before the admin requests the reversal. A now has ₹70 and B has ₹10. Returning ₹30 would overdraw B. We propose rejecting the request without posting either reversal entry. A keeps ₹70, B keeps ₹10, and the transfer and subsequent spend remain visible. The unsuccessful request does not consume the original transfer’s eligibility for a later reversal.

**SQLite option.** SQLite does not implement table-level `GRANT` or `REVOKE`. Define two triggers on `ledger_entries`, one `BEFORE UPDATE` and one `BEFORE DELETE`. Each runs `SELECT RAISE(ABORT, 'ledger is append-only');` when an existing row would change. This aborts the statement and leaves the row intact. Inserts of new postings remain available. This protects against direct updates and deletes while the triggers are installed; anyone who can change the schema could remove them.

**PostgreSQL option.** Use a non-owner, non-superuser application role with only the ledger privileges it needs, such as `SELECT` and `INSERT`. Remove direct mutation grants with `REVOKE UPDATE, DELETE, TRUNCATE ON ledger_entries FROM app_role;` and check that the role cannot obtain those privileges through other roles or `PUBLIC`. The table owner can change the policy, so use a separate owner for migrations. A row-level `BEFORE UPDATE OR DELETE` trigger that raises an exception can provide a second check. `TRUNCATE` bypasses row-level delete triggers, so the application must also lack the separate `TRUNCATE` privilege.

**FR-4 acceptance check.** Using the application's normal database access, insert a posting, attempt to update and delete it, and verify that its original contents survive both rejected statements. On PostgreSQL, also verify that the role cannot truncate the table. Test two simultaneous reversal requests against the same original: at most one reversal may post.

## Open questions

- Can customers report mistakes outside the application for the v1 demo, or does the SRS need a customer request channel?
- Should the SRS adopt the proposed insufficient-funds policy, and what error should the admin see?

## Sources

- SQLite: [trigger syntax and RAISE](https://sqlite.org/lang_createtrigger.html) and [omitted SQL features](https://sqlite.org/omitted.html).
- PostgreSQL: [table privileges and ownership](https://www.postgresql.org/docs/current/ddl-priv.html) and [TRUNCATE privileges and trigger behavior](https://www.postgresql.org/docs/current/sql-truncate.html).

- [TigerBeetle: Correcting Transfers](https://docs.tigerbeetle.com/coding/recipes/correcting-transfers/) — explains why corrections are recorded as new transfers and how related transfers can be identified. The rupee examples and insufficient-funds policy above are our project’s application of that idea.

## Links

- [[financial-ledger-project-requirements]] — immutable audit trail requirement.
- [[stage-1-requirements]] — Stage 1 requirements work.
- Tracking issue: #8

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
