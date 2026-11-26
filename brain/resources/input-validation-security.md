---
title: Input Validation and API Security
type: research
author: Oct8Hacker
created: 2026-11-04
updated: 2026-11-26
tags: [security, input-validation, authentication, rate-limiting, owasp, api-design]
requirements: [FR-1, FR-3, FR-4, TQ-4, TQ-6, SE-7]
sources:
  - https://owasp.org/API-Security/editions/2023/en/0x11-t10/
  - https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html
  - https://cheatsheetseries.owasp.org/cheatsheets/Mass_Assignment_Cheat_Sheet.html
  - https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html
  - https://stripe.com/blog/rate-limiters
status: draft
---

# Input Validation and API Security

**Summary:** An API must check every input on the server: its type and format (syntax), and whether it makes sense for the operation (semantics). It must accept only the fields the caller is allowed to set, and check authorization separately from validation. On top of that, API keys or JWTs identify the caller, and a rate limiter stops one client from overwhelming the service. OWASP's API Top 10 lists what goes wrong when any of these is missing.

## Key points

### The OWASP API Security Top 10 (2023)
The ten most common API security risks (OWASP), with the ones most relevant to a wallet API in **bold**:

| ID | Risk | In my words |
|---|---|---|
| **API1** | **Broken Object Level Authorization** | Endpoints take object IDs; if the server doesn't check the caller may access *that* object, changing the ID exposes someone else's data. Check it in every function that uses a client-supplied ID |
| **API2** | **Broken Authentication** | Badly built authentication lets attackers steal tokens or pretend to be another user |
| **API3** | **Broken Object Property Level Authorization** | Merges 2019's "Excessive Data Exposure" and "Mass Assignment": the caller can read or write **fields** it shouldn't |
| **API4** | **Unrestricted Resource Consumption** | No limits on requests, CPU, memory or storage leads to denial of service or higher costs |
| API5 | Broken Function Level Authorization | Unclear split between admin and normal functions lets users reach admin actions |
| **API6** | **Unrestricted Access to Sensitive Business Flows** | A business flow (buying, posting) is exposed without considering harm from automated, excessive use. Not necessarily a bug |
| API7 | Server Side Request Forgery | The API fetches a user-supplied URL without validating it |
| API8 | Security Misconfiguration | Missed or insecure configuration settings |
| API9 | Improper Inventory Management | Undocumented hosts, old API versions and debug endpoints left exposed; documentation matters |
| API10 | Unsafe Consumption of APIs | Trusting data from third-party APIs more than user input |

### Input validation (OWASP Input Validation Cheat Sheet)
- **Validation is not the whole defence.** It reduces malformed data, invalid business operations and resource exhaustion, but SQL still needs **parameterized queries**, and authorization is a **separate check**: "a valid account identifier does not mean the caller may access that account".
- **Check syntax and semantics.** Syntax: the right type and format. Semantics: the value makes sense for this operation (the cheat sheet's example: a booking's end date must be after its start date), including consistency between related fields.
- **Rules per kind of field:**

| Input | Rules |
|---|---|
| Fixed choices | Exact membership in the allowed set |
| Numbers and dates | Type, format, minimum and maximum |
| Strings | Length limits and the allowed characters or structure |
| Objects | Allowed fields, required fields, rules for missing or null |
| Arrays | Min/max item count; validate every item |

- **Allowlist, not denylist.** Define what is accepted and reject everything else; don't try to spot every malicious string. Removing "suspicious" characters can change the meaning and still doesn't make a query safe.
- **Parse safely, then validate.** Apply request size and parser limits (e.g. JSON nesting depth) *before* parsing; a schema check after parsing can't save a parser that already ran out of memory. "Converting text to an integer only establishes a type": it does not make the amount acceptable.
- **JSON schemas:** explicitly set required fields and reject unknown (additional) properties; listing a property alone does neither.
- **Reject invalid requests outright**; never continue with partly validated data.
- **Regex:** match the **whole** value (e.g. Python's `fullmatch`), limit length before matching, and avoid patterns that can backtrack badly (a denial-of-service risk).
- **Common pitfalls:** client-only checks (always validate on the server), trusting internal sources, validating only the outer fields, and **logging rejected input verbatim** (log the failure without secrets or full bodies, and escape values to prevent log injection).

### Mass assignment (OWASP Mass Assignment Cheat Sheet)
- **What it is:** a framework auto-binds request fields onto an object, so an attacker adds a field the developer never meant to accept. The cheat sheet's example sets `isAdmin=true` on a sign-up form. Also called autobinding or object injection.
- **Real case:** in 2012 an attacker used mass assignment on GitHub to add their public key to any organization.
- **Fixes:**
  - Use dedicated input objects (**DTOs**) holding only the fields the caller may set.
  - Or explicitly **allowlist** bindable fields.
  - A denylist alone is not enough: a new or forgotten sensitive field stays bindable.
  - DTOs restrict *which fields* can be written; they don't replace authorization for the object and operation.

### REST security (OWASP REST Security Cheat Sheet)
- **HTTPS only**, to protect API keys and tokens in transit.
- **Access control at every endpoint.** REST is stateless, so each call must check the caller may do this operation.
- **API keys:**
  - Require them on every request to protected endpoints.
  - Return **429** if requests come too fast.
  - Revoke a key if the client breaks the usage agreement.
  - **Do not rely only on API keys** for "sensitive, critical or high-value resources"; keys given to third parties are relatively easy to compromise.
- **JWT:**
  - Must be signed (or MACed). Never accept `{"alg":"none"}`.
  - Prefer signatures to MACs: with a shared MAC key, every service that can verify tokens can also forge them.
  - Choose the verification algorithm from your own configuration, **not** from the token's header.
  - Validate `iss` (trusted issuer), `aud` (meant for us) and `exp` (not expired); `nbf` if the profile requires it.
  - Logout before expiry needs a denylist of token IDs (`jti`).
- **Restrict methods:** allowlist the HTTP methods per resource; reject others with **405**.
- **Out-of-order execution:** in multi-step flows (create → pay → confirm), the server must enforce the allowed state transitions, ideally as an explicit state machine. Otherwise an attacker calls the last step directly.
- **Input validation:** don't trust input; check length, range, format and type; use strong types; reject requests over a size limit with **413**; log validation failures (hundreds per second suggests an attack).
- **Content types:** require a supported `Content-Type` on requests with a body and reject others with **415**; never copy the request's `Accept` header into the response's `Content-Type`.
- **Errors:** generic messages, no stack traces or internal hints.
- **Audit logs** before and after security events; sanitize log data.
- **Security headers** for responses browsers may read: `Cache-Control: no-store`, `Content-Type`, `X-Content-Type-Options: nosniff`, `Content-Security-Policy: frame-ancestors 'none'` (plus `Strict-Transport-Security`). Most only matter for browser clients.
- **CORS:** disable it if cross-origin browser calls aren't expected.
- **No credentials in URLs:** API keys and tokens end up in server logs. Send them in headers (or the body for POST/PUT).
- **Security-relevant status codes:** 400 malformed body, 401 missing/wrong credentials, 403 authenticated but not allowed, 404, 405, 413, 415, 429 (rate limit or suspected DoS), 500 without internal details, 503.

### Rate limiting at Stripe (Paul Tarjan, Stripe Blog, 2017)
- **Why:** to stay up when one user causes a traffic spike, runs a runaway script, or floods low-priority requests that crowd out critical ones. Rate limiting fits when clients can space out requests without changing the result.
- **Rate limiter vs load shedder:** a rate limiter decides per user; a **load shedder** decides from the whole system's state and drops low-priority traffic during incidents.
- **Stripe's four limiters:**
  1. **Request rate limiter:** each user gets at most N requests per second, with short bursts allowed. By far the most important and most often triggered; **start here**.
  2. **Concurrent requests limiter:** at most N requests *in progress* at once per user (e.g. 20). Protects expensive endpoints from piled-up retries.
  3. **Fleet usage load shedder:** keeps a share of capacity (e.g. 20%) for critical methods such as creating charges; excess non-critical requests get **503**.
  4. **Worker utilization load shedder:** last line of defence; sheds traffic in order (test mode, then GETs, then POSTs, then critical) and brings it back slowly to avoid flapping.
- **Algorithm:** **token bucket**: each user has a bucket; each request takes a token; tokens refill at a steady rate; an empty bucket means reject. Stripe implements it with Redis.
- **Practical rules:**
  - The limiter must **fail open**: if its code or Redis breaks, requests still go through.
  - Choose **429** or **503** correctly and make the message actionable.
  - Have a kill switch (feature flag), alerts and metrics.
  - **Dark launch** a new limiter first to see what it *would* block.

## How it applies to our project

- **Validation rules for our fields** (*our proposal from the sources above; confirm in the SRS*):

| Field | Syntax | Semantics |
|---|---|---|
| `amount` | *If we choose integer input:* JSON integer in minor units; reject floats like `10.5` and strings. *If we choose decimal strings:* a validated decimal string with at most the currency's minor-unit digits. Topic 2 leaves this open ([[representing-money]]); exact internal arithmetic is required either way (TQ-6) | `> 0` and `<=` a published maximum; never negative (PDF security testing) |
| `currency` | Exactly 3 uppercase letters | Exact member of our supported-currency list; must match both wallets (FR-1, see [[representing-money]]) |
| Wallet / transfer IDs | Our ID format, whole-value match | Must exist (else 404) |
| `reference_id` | Length limit, fixed character set | Unique ([[idempotency-keys]], Decision 4). v1 has no caller identity, so "per caller" really means globally unique; see Open questions |
| `Idempotency-Key` header | Published key format, checked **before** any lookup | See [[idempotency-keys]] |
| Whole body | `Content-Type: application/json` (else 415); size limit (else 413) | No unknown fields; all required fields present |

- **Syntax errors vs semantic errors:** malformed JSON or a wrong type → **400**; well-formed but invalid (negative amount, currency mismatch) → **422**. Both use RFC 9457 problem details listing the bad fields. This matches the draft mapping in [[rest-api-design]].
- **Mass assignment and FR-4:** each endpoint gets its own request DTO with only the fields a client may send. Clients can never set `balance`, entry IDs, `status`, `created_at` or ledger hashes. Balances only change by **appending** ledger entries. Posted rows never change at all: a correction is a new, linked reversal transaction ([[immutable-ledger-reversals]], FR-4). Unknown fields are rejected, not silently ignored.
- **Parameterized queries everywhere**, including the idempotency-key lookup. Validation alone doesn't prevent SQL injection.
- **Authentication in v1:** per the v1 draft, a single admin API key protects **only the admin operations: reversal, reconciliation and verify**. Ordinary operations (create wallet, deposit, transfer, read) need no key in v1; per-user login is v2. The admin key goes in a request **header**, never in the URL, is compared in constant time (our addition, not from these sources) and is never logged. It lives in an environment variable, never in the repo (AGENTS.md rule 3).
- **Authorization (API1, API5):** ordinary callers must **never** reach the admin operations (API5). A missing or wrong admin key on any of them → **401**, and nothing changes: a rejected reversal posts **no ledger entries**. v1 has no per-user ownership checks because it has no users that log in. When v2 adds per-user auth, every endpoint that takes a wallet ID must check that the caller owns it (or return 404 to hide it), and JWTs would need the OWASP rules above.
- **v1 has no caller identity.** Ordinary requests carry no key, and the admin key is shared, so neither can tell one customer from another. Anything described as "per caller" (the `reference_id` and `Idempotency-Key` scope) is effectively **global** in v1. How a caller is identified is an open decision (see Open questions).
- **Allowed methods:** only the methods in our endpoint table; everything else **405**, especially `PUT`/`DELETE` on transfers and ledger entries (FR-4).
- **Workflow rules (out-of-order execution):** a reversal **appends** a separate transaction linked to the original; the original's rows are never updated (FR-4). The API reports a transfer as "reversed" by **following that link**, not by changing a stored status. Only an existing, unreversed transfer can be reversed, and a repeated reversal request must **never create a second reversal**. The server enforces this, not the client.
- **Errors and logs:** generic problem-details messages, no stack traces or SQL. Log validation and authentication failures with metadata only: no API keys, no full bodies.
- **Response headers:** `Cache-Control: no-store` on balance and ledger responses (matches "don't cache financial data" in [[rest-api-design]]), `Content-Type: application/json` or `application/problem+json`, `X-Content-Type-Options: nosniff`. CORS off unless the demo client needs it.
- **Rate limiting is a v2 proposal** (the v1 draft defers it to v2). When added: a request rate limiter per caller (token bucket) returning **429** with problem details. It only works once callers have their own credentials: a per-key limit on a shared key counts everyone together, and v1's ordinary callers have no key at all.
- **Throttling is not balance safety.** A limit on `POST /transfers` doesn't stop two transfers from overdrawing one wallet. Balance safety comes from the database transaction and locking (FR-3, [[database-locking]]), and is tested directly (race test below).
- **Inventory (API9, SE-7):** every endpoint and version is in the OpenAPI document; no undocumented debug endpoints.
- **TQ-4 negative tests**, one per rule:
  - `amount` of `-100`, `0` and above the maximum
  - *If we choose integer input:* `10.5` and the string `"100"` are rejected. *If we choose decimal strings:* too many decimal places for the currency is rejected
  - Unknown currency; currency mismatch between wallets
  - Malformed wallet ID; unknown wallet ID (404)
  - Extra field such as `"balance": 999999` is rejected
  - Body over the size limit (413); wrong content type (415); wrong method (405)
  - **Each admin operation** (reversal, reconciliation, verify) with a missing key and with a wrong key → 401. For the rejected reversal, also assert that **no ledger entries were posted**
  - Reversing an unknown transfer; requesting the same reversal twice creates **only one** reversal
  - **Race test (TQ-4, FR-3):** two distinct ₹80 debits hit a ₹100 wallet at the same time. Exactly one succeeds, the final balance is ₹20, and the rejected transfer posts no entries
  - *Future (v2, with rate limiting):* too many requests → 429

## Open questions

- **Is an API key enough for a money-moving API?** OWASP says not to rely *exclusively* on API keys for high-value resources, but our draft v1 protects reversal, reconciliation and verify with one shared admin key, and ordinary operations with none. Do we accept that for a coursework v1 (documented as a known limitation), or add something more (e.g. JWT, or mutual TLS as OWASP suggests for highly privileged services)?
- **How is a caller identified in v1?** Ordinary endpoints have no key and the admin key is shared, so "unique per caller" (for `reference_id` and `Idempotency-Key`) can only mean globally unique. Do we accept global uniqueness for v1, or add a lightweight client ID? Team decision (raised by OmAghera on #14).
- **Integer minor units or decimal strings in JSON?** Open in topic 2 ([[representing-money]]). The validation rules and tests above cover both.
- **Should the v2 rate limiter fail open?** Stripe says yes, because the limiter protects availability, not correctness. That seems right for us too, since balances are protected by the database, not the limiter.
- **Maximum transfer amount:** what limit do we publish, and is it per currency?
- **Missing source for ISO 4217:** this note relies on [[representing-money]] for currency codes and minor units rather than the ISO list itself.
- The Stripe post is from **2017** and describes Stripe's production scale (Redis cluster, fleets of workers). The ideas apply; the infrastructure is far beyond what we need.

## Sources
- OWASP, "OWASP Top 10 API Security Risks – 2023". https://owasp.org/API-Security/editions/2023/en/0x11-t10/
- OWASP Cheat Sheet Series, "Input Validation Cheat Sheet". https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html
- OWASP Cheat Sheet Series, "Mass Assignment Cheat Sheet". https://cheatsheetseries.owasp.org/cheatsheets/Mass_Assignment_Cheat_Sheet.html
- OWASP Cheat Sheet Series, "REST Security Cheat Sheet". https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html
- Paul Tarjan, "Scaling your API with rate limiters", Stripe Blog, 30 March 2017. https://stripe.com/blog/rate-limiters

## Links
- Project: [[stage-1-requirements]]
- Requirements: [[financial-ledger-project-requirements]] (FR-1, FR-4, TQ-4, TQ-6, security testing)
- Related: [[idempotency-keys]], [[representing-money]], [[immutable-ledger-reversals]]
- Related: [[rest-api-design]] (status codes, RFC 9457 errors)
- Planned: `concurrency-testing`
- Cited by [ADR-003](../../docs/adr/ADR-003-idempotency.md)
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
