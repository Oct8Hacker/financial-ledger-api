---
title: Representing money and currencies
type: research
author: OmAghera
created: 2026-11-02
updated: 2026-11-02
tags: [money, currencies, precision]
requirements: [FR-1, TQ-6]
sources:
  - https://docs.stripe.com/currencies
  - https://docs.python.org/3/tutorial/floatingpoint.html
  - https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html
status: draft
---

# Representing money and currencies

**Summary:** For v1, I propose storing each amount as a whole number of minor units alongside its currency.

## Key points

- The same integer can mean different amounts. INR has two decimal places, so 100 paise means ₹1.00. JPY has zero decimal places, so 100 minor units means ¥100.
- Binary floating-point approximates common decimal fractions. In Python, adding 0.1 three times does not compare equal to 0.3. In paise, 10 + 10 + 10 equals 30 exactly.
- An exact decimal type can also represent these amounts when parsed directly from text. Integer minor units suit our v1 deposits and transfers because each posting is a whole number of the currency’s smallest unit.

## How it applies to our project

**TQ-6.** A has ₹100.50 and sends ₹30.25. In paise, 10050 − 3025 = 7025, so A has ₹70.25 left. If the API accepts decimal strings, it should reject "10.005" INR before posting. That amount is 1000.5 paise, and rounding it would change the requested transfer.

**FR-1.** Under the draft v1 rules, both wallets in a transfer must use the same currency. An INR-to-JPY request should return HTTP 422 with currency_mismatch and post neither entry. Reconciliation checks debits and credits separately for each currency. If one wallet holds ₹1.00 and another holds ¥100, report those totals separately. Currency conversion is planned for v2.

## Open questions

- Should the API accept 10050 minor units or the decimal string "100.50" for ₹100.50?
- Which currencies will v1 support?

## Sources

- [Stripe: specifying amounts](https://docs.stripe.com/currencies#specify-amounts-in-api-requests)
- [Python: floating-point arithmetic](https://docs.python.org/3/tutorial/floatingpoint.html)
- [SIX: ISO 4217 currency codes and minor units](https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html)

## Links

- Related: [[stage-1-requirements]]
