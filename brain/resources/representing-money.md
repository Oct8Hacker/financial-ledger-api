---
title: Representing money and currencies
type: research
author: OmAghera
created: 2026-11-02
updated: 2026-11-03
tags: [money, currencies, precision]
requirements: [FR-1, FR-5, TQ-6]
sources:
  - https://docs.stripe.com/currencies
  - https://docs.python.org/3/tutorial/floatingpoint.html
  - https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html
  - https://docs.tigerbeetle.com/coding/data-modeling/
  - https://sqlite.org/datatype3.html
status: draft
---

# Representing money and currencies

**Summary:** For v1, I propose storing each amount as a whole number of minor units alongside its currency.

## Key points

- For each supported currency, use the three-letter ISO 4217 code and its minor-unit exponent. Display amount = minor units ÷ 10^exponent. INR has exponent 2, so 10050 ÷ 100 = ₹100.50. JPY has exponent 0, so 100 ÷ 1 = ¥100. [SIX, ISO 4217 currency list](https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html)
- Binary floating-point approximates common decimal fractions. In Python, adding 0.1 three times does not compare equal to 0.3. In paise, 10 + 10 + 10 equals 30 exactly.
- An exact decimal type can also represent these amounts when parsed directly from text. Integer minor units suit our v1 deposits and transfers because each posting is a whole number of the currency’s smallest unit.

## How it applies to our project

**Storage example.** If we choose SQLite, declaring a column NUMERIC does not guarantee exact decimal storage. Inserting the text '100.50' into such a column yields the REAL value 100.5. That particular value is exactly representable in binary, but many other amounts are not. Validating whole minor units and storing 10050 as an integer gives us exact arithmetic within the supported integer range. [SQLite storage classes and affinity](https://sqlite.org/datatype3.html)

**Ledger example.** TigerBeetle groups accounts into ledgers. A ledger can represent one currency, and a direct transfer requires both accounts to belong to the same ledger. Using separate INR and JPY ledgers illustrates how our v1 rule can prevent a cross-currency posting. [TigerBeetle data modeling](https://docs.tigerbeetle.com/coding/data-modeling/)

**TQ-6.** A has ₹100.50 and sends ₹30.25. In paise, 10050 − 3025 = 7025, so A has ₹70.25 left. If the API accepts decimal strings, it should reject "10.005" INR before posting. That amount is 1000.5 paise, and rounding it would change the requested transfer.

**FR-1.** Under the draft v1 rules, both wallets in a transfer must use the same currency. An INR-to-JPY request should return HTTP 422 with currency_mismatch and post neither entry. Reconciliation checks debits and credits separately for each currency. If one wallet holds ₹1.00 and another holds ¥100, report those totals separately. Currency conversion is planned for v2.

### Draft requirements review

**Review of draft FR-1.1–FR-1.10.** I support one owner per wallet (1.1). The one-wallet-per-user-per-currency limit (1.2) is a product choice for team confirmation. I support fixed wallet currencies and an explicit supported list (1.3–1.4), exact minor-unit amounts and matching entry currencies (1.5–1.6), balanced postings per currency and rejection of cross-currency transfers (1.7–1.8). A separate funding account per currency (1.9) fits this model, although deposit authorization is a separate decision. I support per-currency statements and reconciliation (1.10, FR-5).

## Open questions

- Should the API accept 10050 minor units or the decimal string "100.50" for ₹100.50?
- Which currencies will v1 support?

## Sources

- [Stripe: specifying amounts](https://docs.stripe.com/currencies#specify-amounts-in-api-requests)
- [Python: floating-point arithmetic](https://docs.python.org/3/tutorial/floatingpoint.html)
- [SIX: ISO 4217 currency codes and minor units](https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html)

## Links

- Related: [[stage-1-requirements]]
- Wallet postings: [[double-entry-bookkeeping]]
- Review discussion: #7
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
