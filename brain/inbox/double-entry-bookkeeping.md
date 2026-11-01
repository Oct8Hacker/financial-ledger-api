---
title: Double-entry bookkeeping
type: research
author: OmAghera
created: 2026-11-01
updated: 2026-11-01
tags: [ledger, accounting, wallets]
requirements: [FR-1, TQ-1]
sources: ["https://docs.tigerbeetle.com/coding/financial-accounting/"]
status: draft
---

# Double-entry bookkeeping

**Summary:** On the operator's books, a customer wallet represents a liability. Its balance tells us how much the operator owes the customer.

## Key points

- Credits increase liabilities and debits decrease them. For assets such as the operator's bank account, debits increase the balance.
- A transfer between two customer wallets shifts the operator's obligation from one customer to another. The sender's debit equals the recipient's credit.
- Starting from zero, a wallet's balance is its total posted credits minus its total posted debits. Deposits and incoming transfers both contribute credits.

## How it applies to our project

For FR-1, suppose B opens the period with ₹20 backed by earlier entries. A sends B ₹100, so we debit A and credit B. B then sends A ₹15, so we debit B and credit A. B closes at ₹20 + ₹100 − ₹15 = **₹105**. For TQ-1, a test can check both equal postings for each transfer and B's closing balance.

For an actual cash deposit of ₹150, the operator could debit its bank asset and credit the customer's wallet liability. This example assumes the operator received cash.

## Open questions

- What does the system funding account represent in our demo, and which event authorizes a deposit against it?

## Sources

- [TigerBeetle, Financial Accounting](https://docs.tigerbeetle.com/coding/financial-accounting/) — account types and debit/credit conventions. The wallet examples above apply those conventions to our project.

## Links

- Related: [[stage-1-requirements]]
- Tracking issue: #3
