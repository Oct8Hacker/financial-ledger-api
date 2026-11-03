---
title: Immutable ledger and reversals
type: research
author: OmAghera
created: 2026-11-03
updated: 2026-11-03
tags: [ledger, reversals, audit-trail]
requirements: [FR-4]
sources: ["https://docs.tigerbeetle.com/coding/recipes/correcting-transfers/"]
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

**FR-4 acceptance check.** Attempt to update and delete a posted entry directly using the application’s database access. Both operations should fail and the entry should remain intact. Database permissions or triggers are candidate enforcement mechanisms once the team chooses its stack. Also test two simultaneous reversal requests against the same original: at most one reversal may post.

## Open questions

- Can customers report mistakes outside the application for the v1 demo, or does the SRS need a customer request channel?
- Should the SRS adopt the proposed insufficient-funds policy, and what error should the admin see?

## Sources

- [TigerBeetle: Correcting Transfers](https://docs.tigerbeetle.com/coding/recipes/correcting-transfers/) — explains why corrections are recorded as new transfers and how related transfers can be identified. The rupee examples and insufficient-funds policy above are our project’s application of that idea.

## Links

- [[financial-ledger-project-requirements]] — immutable audit trail requirement.
- [[stage-1-requirements]] — Stage 1 requirements work.
- Tracking issue: #8
