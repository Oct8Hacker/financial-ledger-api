---
title: Double-entry bookkeeping
type: research
author: OmAghera
created: 2026-11-01
updated: 2026-11-02
tags: [ledger, accounting, wallets]
requirements: [FR-1, FR-5, TQ-1]
sources: ["https://docs.tigerbeetle.com/coding/financial-accounting/"]
status: draft
---

# Double-entry bookkeeping

**Summary:** On the operator's books, a customer wallet represents a liability. Its balance tells us how much the operator owes the customer.

## Key points

- Credits increase liabilities and debits decrease them. For assets such as the operator's bank account, debits increase the balance.
- A transfer between two customer wallets shifts the operator's obligation from one customer to another. Every transaction must have equal total debits and credits within its currency. A simple wallet transfer therefore needs two postings: debit the sender and credit the recipient by the same amount. FR-5 reconciliation checks this equality across the ledger and checks each wallet balance against its entries.
- Because credits increase the operator's liability and debits reduce it, a wallet starting at zero has a balance equal to its total posted credits minus its total posted debits. Deposits and incoming transfers both contribute credits.

## How it applies to our project

For FR-1, suppose B opens the period with ₹20 backed by earlier entries. A sends B ₹100, so we debit A and credit B. B then sends A ₹15, so we debit B and credit A. B closes at ₹20 + ₹100 − ₹15 = **₹105**. For TQ-1, a test can check both equal postings for each transfer and B's closing balance.

Under the team's draft FR-1.9, each supported currency has one system funding account. New funds enter a wallet through the funding account for that same currency. For a simulated ₹150 deposit, treating the INR system funding account as the operator's cash asset, debit it ₹150 and credit the customer's INR wallet ₹150.

Topic 2 covers exact amounts (₹150 is 15,000 paise). Topic 3 covers corrections through reversal entries that preserve the original postings.

## Open questions

- Which event or permission authorizes a simulated deposit against the system funding account?

## Sources

- [TigerBeetle, Financial Accounting](https://docs.tigerbeetle.com/coding/financial-accounting/) — account types and debit/credit conventions. The wallet examples above apply those conventions to our project.

## Links

- Related: [[stage-1-requirements]]
- Tracking issue: #3. Funding-account scope: draft FR-1.9 in the team's research plan, discussed in PR #4.
