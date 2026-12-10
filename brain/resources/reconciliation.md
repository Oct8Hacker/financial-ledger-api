---
title: Ledger reconciliation
type: research
author: OmAghera
created: 2026-11-06
updated: 2026-11-26
tags: [reconciliation, ledger, stage-1, consistency]
requirements: [FR-1, FR-3, FR-4, FR-5, TQ-3, TQ-6]
sources:
  - https://docs.tigerbeetle.com/coding/financial-accounting/
  - https://docs.stripe.com/reports/balance
  - https://www.postgresql.org/docs/current/transaction-iso.html
  - research-topics-v1.md
  - financial-ledger-project-requirements.md
status: draft
---

# Ledger reconciliation

**Summary:** Reconciliation checks that ledger debits equal credits per currency and that every stored wallet balance agrees with its ledger entries (FR-5). All comparisons must use the same consistent snapshot so concurrent transfers do not create false mismatches.

Research for Topic 4. The endpoint behavior below is a Stage 1 proposal for human review, not an implementation or an accepted ADR.

## Key points

### What does credits = debits prove?

Across all accounts in one currency, equal totals prove that recorded debits and credits offset in aggregate. Include the system funding account when summing postings. A missing INR 5 debit in one transaction and a missing INR 5 credit in another cancel in the totals. To detect those errors, also check each transaction in its currency. Even a balanced transaction can credit the wrong wallet.

Draft FR-1.10 requires a separate comparison for each currency. Adding INR to JPY would hide which currency has a discrepancy. See the draft currency rules in [[representing-money]].

### How do we check stored balances against ledger sums?

For every customer wallet, sum its posted credits and subtract its posted debits, then compare the result with its stored balance. A wallet with no entries has an expected balance of zero. Customer wallets are liabilities from the operator's perspective. For the funding asset, debits increase its balance and credits decrease it. [TigerBeetle financial accounting](https://docs.tigerbeetle.com/coding/financial-accounting/)

Use one snapshot for the entire comparison. In PostgreSQL, successive ordinary queries under Read Committed can see a transfer commit between reads. A read-only Repeatable Read transaction sees one snapshot and incurs no serialization conflicts, so the scan needs no retry loop for that particular failure. [PostgreSQL Repeatable Read](https://www.postgresql.org/docs/current/transaction-iso.html#XACT-REPEATABLE-READ)

### What should the endpoint return on a mismatch?

For a completed scan, propose HTTP 200 with a mismatch outcome. Identify the affected currency or wallet and show the totals or balances that differ, in explicit units. For a wallet, report the signed difference as stored minus ledger-derived. Leave repair to a separate action. Stripe's Balance Summary illustrates why each reported amount needs a currency and a unit. [Stripe Balance Summary](https://docs.stripe.com/reports/balance#balance-summary)

## How it applies to our project

### FR-5 checks and scope

Propose an administrator-only, read-only scan of all committed ledger history and all wallets at one snapshot. Include wallets with no entries, whose expected balance is zero, and all funding postings when calculating currency totals. Include posted reversals as additional entries; do not exclude the original reversed transaction or count rejected requests as money movements.

For each currency, calculate total_debits and total_credits independently from ledger postings. For each customer wallet, independently calculate ledger_balance = credits - debits and compare it with stored_balance. Define difference = stored_balance - ledger_balance. Use exact arithmetic with sufficient aggregate range; do not round a mismatch away or permit floating-point tolerance (TQ-6).

Global totals can conceal offsetting errors in different transactions. Checking debit/credit equality for each transaction and currency would strengthen diagnostics; confirm this additional scope with the team. These checks do not replace the separate tamper-evidence mechanism.

### Worked example: deposit and transfer

Amounts below are INR major units for readability; calculations and the proposed response use paise.

| Activity | Debit | Credit |
|---|---|---|
| Simulated deposit of INR 100 into A | Funding asset: 100 | A wallet: 100 |
| Transfer INR 30 from A to B | A wallet: 30 | B wallet: 30 |
| Total INR postings | 130 | 130 |

The total of 130 on each side measures recorded activity, not money held in the wallets. The ledger-derived wallet balances are A = 70 and B = 30. If stored balances are A = 70 and B = 25, currency totals pass but B fails the wallet check: expected 3000 paise, stored 2500, difference -500.

Adding a new balanced 500-paise transfer would still balance the ledger but falsely record another money movement and raise B's ledger-derived balance to 3500. The correct investigation is why the stored balance diverged. Rebuilding it from a trusted ledger could be a separate controlled repair; this endpoint should only report the mismatch.

### FR-3 / FR-5: consistent reads

Suppose the scan reads A's stored balance as 10000 paise. A concurrent transfer then commits the wallet updates and ledger entries together. A second scan query now derives 7000 from the ledger. Under Read Committed these individually valid reads can produce a false mismatch.

Propose one read-only PostgreSQL Repeatable Read transaction for all scan queries. A snapshot established before the transfer sees both old values; one established after its commit sees both new values. This assumes money movements update ledger and balances atomically. Do not split a scan into fresh transactions for each page and claim one consistent result.

The existing [[database-locking]] note proposes PostgreSQL for transfers. This snapshot proposal concerns reconciliation reads; it does not replace transfer locking or record a stack ADR. Final database configuration and query design belong in design work.

### Proposed response and acceptance cases (FR-5, TQ-3)

A completed scan should distinguish ok from mismatch and report currency totals, the number of wallets checked, and each affected wallet's ID, currency, stored balance, ledger-derived balance and signed difference. Label amount units explicitly. Include scan timing and explain that the result describes its snapshot, not necessarily the balances at response time.

Propose HTTP 200 for a completed scan with either outcome. An authorization failure or interrupted/database-failed scan is an error, never a successful ok result. Exact route, fields and error codes require team agreement.

Acceptance cases for future implementation:

1. Empty ledger and zero-balance wallets: both checks pass.
2. Valid deposits, transfers and posted reversals: both checks pass; funding entries are included.
3. Test fixture with B's stored balance 2500 instead of 3000: totals pass; B is reported with difference -500.
4. Deliberately unbalanced ledger fixture: report the affected currency's unequal totals. Build the fixture in an isolated test database, not by changing production ledger rows.
5. Multiple supported currencies: evaluate independently; opposite discrepancies in different currencies must not cancel.
6. A transfer commits between scan queries: the scan remains internally consistent and reports no false mismatch on otherwise valid data.
7. Unauthorized caller cannot run the administrative scan; an incomplete scan cannot return ok.

## Open questions

- Agree the endpoint route, authorization mechanism, response schema and how to expose or page a large mismatch list without changing the snapshot used to calculate it.
- Should v1 also report per-transaction imbalance and stored system-account balance mismatches, beyond the required currency totals and customer-wallet checks?
- What scan duration/size limits are acceptable, and how should timeout or incomplete results be reported?
- Is a separate audited balance-rebuild operation needed in v1, or is repair deferred? Reconciliation itself must not silently repair data.

## Sources

- [TigerBeetle: Financial Accounting](https://docs.tigerbeetle.com/coding/financial-accounting/) - double-entry bookkeeping and account-type balance directions.
- [Stripe: Balance Summary](https://docs.stripe.com/reports/balance#balance-summary) - activity, opening/closing balances and currency-labelled report fields.
- [PostgreSQL: Transaction Isolation](https://www.postgresql.org/docs/current/transaction-iso.html) - Read Committed and Repeatable Read snapshot behavior.
- [[financial-ledger-project-requirements]] - FR-5 administrative reconciliation and TQ-3 functional coverage.

## Links

- Related: [[stage-1-requirements]], [[double-entry-bookkeeping]], [[representing-money]], [[immutable-ledger-reversals]], [[database-locking]]

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Cited by [ADR-002](../../docs/adr/ADR-002-concurrency.md)
- DEMO ONLY (deliberate CI failure, do not merge): see [[this-note-does-not-exist]]
