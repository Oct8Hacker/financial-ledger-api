---
title: Idempotency Keys
type: research
author: Oct8Hacker
created: 2026-11-02
updated: 2026-11-26
tags: [idempotency, api-design, http, retries]
requirements: [FR-2, TQ-1]
sources:
  - https://medium.com/@reetesh043/rest-api-design-what-is-idempotency-18218e1ff73c
  - https://stripe.com/blog/idempotency
  - https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
status: draft
---

# Idempotency Keys

**Summary:** An operation is idempotent when doing it many times leaves the system in the same state as doing it once. For operations that are not naturally idempotent, like a payment, the client sends a unique idempotency key so the server can recognise a repeat and run the operation only once. Clients then retry failed requests with exponential backoff and random jitter. An IETF draft standardises the `Idempotency-Key` header, a payload "fingerprint", and the error codes 400, 422 and 409.

## Key points

### Idempotency and idempotency keys
- The term comes from maths: the same outcome however many times you apply the operation. The *state* must end up the same; the response does not have to be identical every time. (Kumar)
- An **idempotency key** is a unique ID for one operation. The **client** generates it (the article suggests a UUID) and sends it in a header. (Kumar)
- The **server** stores the key with the operation's outcome. If the same key arrives again, it returns the stored response instead of running the operation again. (Kumar)
- Keys should be stored for a **limited time**: long enough to cover the client's retry window, but not forever, so storage does not grow without limit. (Kumar)
- Other ways to get idempotency without keys: check whether the change is already applied before doing it, or use conditional SQL (`UPDATE ... WHERE email != 'new@example.com'`). These suit "set a value" operations. (Kumar)
- Stripe accepts the `Idempotency-Key` header on its **mutating endpoints** (its POST requests). The client makes up a unique value per operation and reuses the *same* value on every retry. (Stripe)

### Why retries are ambiguous (the reason keys exist)
A request between client and server can fail in three ways (Stripe):
1. **The connection never opens.** The server saw nothing, so retrying is clearly safe. With a key, the server treats the retry as new.
2. **It fails partway through the work.** The outcome is unknown to the client. With a key, the server finishes or recovers the work. If the server used an ACID database transaction that rolled back, the retry can simply run the whole operation again.
3. **The work succeeds but the response is lost.** The client thinks it failed. With a key, the server returns the cached result instead of charging again.

Without a key the client cannot tell cases 2 and 3 apart, so retrying risks a double charge. With a key, "retry until it succeeds" becomes safe for every case: the article calls this getting "exactly once" behaviour.

**Limit (our observation):** this only holds **while the server still stores the key**. Once a key expires and is purged, a retry with it looks like a brand-new request and could post the transfer again. That is why the storage time must cover the client's retry window (Kumar, above), and why we add a permanent business reference on top (Decision 4).

### The IETF standard: Idempotency-Key header (draft)
The IETF HTTPAPI working group is standardising the header. The version read here is **draft-08 (22 October 2026)**. It is still an Internet-Draft, which the document itself says should only be cited as "work in progress", so details may change. (IETF)

- **Which methods:** per RFC 9110, OPTIONS, HEAD, GET, PUT and DELETE are idempotent; **POST and PATCH are not**. The header exists to make those two fault-tolerant. (IETF)
- **Syntax:** the value is a Structured Field *String*, so it is written **in quotes**: `Idempotency-Key: "<uuid-v4>"`, where the draft's own example value is a version-4 UUID. (IETF)
- **Uniqueness:** a key MUST be unique and MUST NOT be reused with a different request payload. The server defines what "unique" means and the client follows it. A **UUID** or similar random ID is RECOMMENDED. (IETF)
- **Expiry and time-based keys:** a server MAY require *time-based* keys so it can purge each key once it expires. It SHOULD define an expiry policy and publish it in its documentation. The draft does not say how a time-based key is built. (IETF)
- **The server publishes the rules:** it MUST document its idempotency behaviour, including expiry, and it owns the key's whole lifecycle. (IETF)

#### Idempotency fingerprint
- A **fingerprint** is computed by the *server* from the request payload and used together with the key to decide whether a request is "the same". (IETF)
- Allowed approaches: a checksum of the whole payload, a checksum of selected fields, comparing every field's value, comparing selected fields, or a request digest/signature. (IETF)
- This is the "hash of the body" idea: if the key matches but the fingerprint does not, the client has reused a key for a *different* request.

#### How the server enforces it (IETF)
| Situation | What the server SHOULD do |
|---|---|
| **First request**: key and fingerprint not seen before | Process it normally |
| **Retry after the original finished** | Respond as if the request was completed as the user intended (e.g. return the stored result) |
| **Retry while the original is still running** (concurrent) | Return a conflict error (409) |

#### Error codes (IETF)
| Code | When | Example title |
|---|---|---|
| **400 Bad Request** | The `Idempotency-Key` header is **missing** on an operation documented as requiring it | "Idempotency-Key is missing" |
| **422 Unprocessable Content** | The key is **reused with a different payload** | "Idempotency-Key is already used" |
| **409 Conflict** | The **same request is retried while the first is still being processed** | "A request is outstanding for this Idempotency-Key" |

- Error bodies use **RFC 9457 Problem Details** (`application/problem+json`) with a link to the documentation. Alternatively, a `Link` header can point to the docs. (IETF)
- After a 400 or 422 the client MUST **fix the request** before retrying. After a 409 no fix is needed: wait and retry. (IETF)
- Other errors (401, 403, 429, 5xx) follow the server's own documentation. (IETF)

#### Security (IETF)
- **Injection:** if the server does not validate the key before using it in a lookup, a malicious key can attack the server.
- **Data leaks:** if keys are low-entropy (guessable), an attacker can guess other clients' keys and read their cached responses.
- **Defences:** publish a fixed key format, **validate every key** against it before processing, and look keys up by a **composite key**: the client's key combined with client attributes only the server knows.

#### Who uses it (IETF)
Stripe, Adyen, Dwolla, WorldPay and others use the `Idempotency-Key` header. Some use their own names for the same idea, e.g. PayPal (`PayPal-Request-Id`), RazorPay (`X-Payout-Idempotency`) and Square (a field in the request body).

### Exponential backoff and random jitter
- **Exponential backoff:** after the first failure the client waits a short time. If it keeps failing, the wait grows in proportion to 2ⁿ (n = number of failures), so clients stop hammering a server that is already down. (Stripe)
- **Thundering herd:** if a server problem makes many clients fail at about the same moment, their backoff timers line up and they all retry together, overloading the server again. (Stripe)
- **Random jitter:** add a random amount to each client's wait so retries spread out and the server gets room to recover. (Stripe)
- Stripe's three rules: handle failures **consistently** (clients retry), **safely** (idempotency keys) and **responsibly** (backoff and jitter). (Stripe)

### The stripe-ruby library
- Stripe's official Ruby client **retries failed requests automatically**: it attaches an idempotency key and waits with increasing backoff plus jitter between attempts. The article points to the library's code on GitHub but shows no Ruby code or option names. (Stripe)
- **Lesson for us:** good client libraries hide retries from the developer, and that is only safe because the server supports idempotency keys.

### Safe vs idempotent methods
- **Safe** methods (GET, HEAD) only read; they have no side effects on the server. (Kumar)
- **Idempotent** methods (PUT, DELETE) may change state, but repeating them adds no further change after the first time. (Kumar)
- Every safe method is idempotent, but not every idempotent method is safe. **POST is neither by default**; idempotency keys are how you make it idempotent. (Kumar)
- Under HTTP semantics PUT and DELETE are idempotent: PUT creates or fully replaces a resource, and a partial change is a PATCH. (Stripe)

### Why it matters, including user experience
- Retries become safe: after a timeout or server error the client can simply try again, which keeps error handling simple. (Kumar)
- In payments and banking, it stops a customer being charged twice for one transaction. (Kumar)
- **User experience:** if a user clicks "submit" twice, on purpose or by accident, only one resource or payment is created. The app feels forgiving. (Kumar)
- **Developer experience:** the client needs only one simple rule for every failure ("retry with the same key until it succeeds"), instead of guessing whether each failure is safe to retry. (Stripe) For us, that rule holds within the key's 24-hour retention window; see the limit above.
- Implementation costs effort: storing keys and keeping them consistent needs planning, and idempotency should not be forced onto operations where it does not fit. (Kumar)

## How it applies to our project
- **FR-2:** a transfer is a POST and is *not* naturally idempotent (moving ₹100 twice is two transfers), so a state check is not enough. We need idempotency keys. Every money-moving endpoint (transfers, deposits) must **require** the `Idempotency-Key` header.
- **Error codes, following the IETF draft:**
  - **400** when the key is missing.
  - **422** when a key is reused with a different payload.
  - **409** when the same request arrives while the first is still running. This only happens with the claim-first design; with lock-and-wait the duplicate waits instead (see Decision 2 and Open questions).

  Each error uses an RFC 9457 problem body, which matches the error format in our draft v1 scope.
- **Fingerprint (TQ-1):** store a fingerprint of the request body with each key and compare it on every retry. The draft allows a checksum of the whole payload. *Our choice, to confirm in an ADR:* a SHA-256 hash of the body.
- **Three separate protections**, which the draft's security section touches on but which are easy to mix up:
  1. **Format validation (server):** check the key against our published format (e.g. a UUID) before any lookup. This stops **injection** and gives us a "malformed key" negative test (TQ-4). It does **not** stop guessing: a predictable value can still be a perfectly valid UUID.
  2. **Unpredictable keys (client):** clients generate keys from a strong random source (e.g. UUID v4), never from counters or timestamps. This is what makes keys hard to **guess**. We state it in the API documentation (SE-7), but the server cannot enforce it.
  3. **Authorization (server):** a stored response is only replayed to the **caller that created it**. The lookup includes the authenticated caller identity (in v1, the API key), not just the key. An endpoint or a wallet ID sent by the caller does not prove who the caller is.
- **Key scope:** keys are unique **per caller**. In v1 there is a single admin API key, so this is effectively global, which matches the v1 draft's globally unique keys. The lookup does **not** include the endpoint or the source wallet. The endpoint and the whole body (including the source wallet) are covered by the stored fingerprint instead. So reusing a key with a different source wallet finds the old key, fails the fingerprint check and gets **422**; it can never start a second transfer. (This replaces an earlier idea of scoping the lookup to endpoint and source wallet, which OmAghera showed could let a reused key start a second transfer.)
- **Publish our idempotency rules** (required header, key format, expiry, error codes) in the API documentation (SE-7). The draft says servers MUST do this.
- Store the key together with its fingerprint, status and stored response, and replay that response on a retry (see Decisions below).
- Save the ledger entries, the stored response and the key's `completed` status in **one database transaction**. Then a failure partway through (case 2) rolls everything back, and the retry safely starts over (FR-3, FR-4).
- Keys expire after **24 hours** (see Decisions below).
- **After the key expires**, a client with an uncertain outcome must **not** retry blindly. It looks the transfer up by its `reference_id` first (e.g. `GET /v1/transfers?reference_id=...`, *our proposal*). Even if it does retry, the UNIQUE `reference_id` stops a second transfer (Decision 4). We publish this in the API documentation (SE-7).
- **`simulate-transfer` skill and our tests:** retry with the same key and check that the balance changes only once. Any retry loop we write should use exponential backoff with jitter, not a fixed delay.
- **TQ-1 / TQ-4:**
  - Unit tests for fingerprint hashing and key handling.
  - Negative tests:
    - A missing key gets 400.
    - A malformed key gets rejected.
    - The same key with a different body gets 422.
    - Two concurrent requests with the same key: **exactly one transfer posts** and the balance changes once. The second request gets either 409 (claim-first) or the replayed response (lock-and-wait), depending on the design the ADR picks.
    - The same key with a different source wallet gets 422 (key scope above).
    - The same `reference_id` with a different payload gets 422, even with a new key (Decision 4).
  - **Acceptance test (lost response, suggested by OmAghera):** commit a transfer, simulate losing the response, then retry within the 24-hour window with the same key and payload. The retry returns the **original transfer ID**, and the ledger holds **exactly one debit/credit pair**.
  - **After expiry:** retry the same operation with a new key but the same `reference_id`. The original transfer is returned, and the ledger still holds exactly one debit/credit pair.
- The article's example sends `"amount": 100` without saying what unit it is. Our API must state that amounts are integer minor units (TQ-6).

## Decisions
Proposed by Oct8Hacker after reviewing the sources. These are team decisions, not facts from the sources, and need confirming in the SRS and the idempotency ADR.

1. **The key check and the transfer are atomic.** Two identical requests can never both post a transfer: **exactly one transfer posts**, whichever design we choose. This resolves the flagged Medium claim below. Whether this is one locked transaction (lock-and-wait) or a committed claim row first (claim-first) is the open question below; the locking details depend on `database-locking` and `acid-transactions`.
2. **Each stored key has a status**: `in_progress` or `completed`. A request that finds `completed` gets the stored response replayed. What a **concurrent** duplicate sees depends on the open question below: with lock-and-wait it waits and then gets the replayed response; with claim-first it gets **409** and retries later. Each stored key holds the key, the fingerprint, the status and the response.
3. **Keys live for 24 hours**, and this is published in our API documentation, as the IETF draft requires. The sources give no specific number; 24 hours is our choice.
4. **Every transfer carries a permanent business reference** (`reference_id`, e.g. an order ID), added after OmAghera's review of #6. It is our idea, not from the three sources:
   - The client **must** send it, and it stays the same on every retry of the same operation.
   - The `transfers` table has a **UNIQUE constraint** on it (per caller), and it **never expires**. Transfer rows are never deleted (FR-4), so this costs almost nothing.
   - Same `reference_id` and same payload: return the **original transfer** (its original ID); never create a new one.
   - Same `reference_id` but a different payload (amount, wallets, currency): **422**, like a fingerprint mismatch.

   The two layers do different jobs:

   | Layer | Lifetime | Job |
   |---|---|---|
   | `Idempotency-Key` | 24 hours | Replays the exact stored response; handles concurrent duplicates |
   | `reference_id` | Forever | Guarantees one transfer per business operation, even after the key expires |

## Open questions
- **Flagged claim (resolved by Decision 1):** the Medium article says idempotency "supports concurrency". On its own it does not: two identical requests could both run unless the key check and the transfer are atomic.
- **Time-based keys (for team discussion):** the IETF draft allows a server to *require* time-based keys so they can be purged on expiry, but gives no format. Do we want this, or a UUID plus a server-side `created_at` timestamp for expiry?
- **`reference_id` details (Decision 4):** should it be required on deposits too, or only transfers? What format and maximum length? Does a retry that finds an existing `reference_id` get 200 with the original transfer, or 409 that points to it?
- Which fingerprint method: a hash of the raw body, or of selected fields? (A raw-body hash treats the same JSON with different spacing or key order as "different".)
- **Lock-and-wait or claim-first?** *Decided 2026-11-08: claim-first, so a concurrent duplicate gets 409 (see [[stage-1-requirements]]). The trade-offs below are kept as the reasoning; the ADR still decides stuck-key recovery.* If Decision 1 is built as one locked transaction (lock-and-wait), a second identical request just waits for the lock and then gets the replayed response, so it never sees `in_progress` and never gets 409. The alternative is **claim first**:
  1. Insert the key row with status `in_progress` (a UNIQUE constraint makes this atomic) and commit straight away.
  2. Do the transfer, save the response and set `completed` in a second transaction.

  A second request then gets 409 immediately (or 422 if the fingerprint differs) and retries later with the same key. To decide in the ADR:
  - How a key stuck `in_progress` after a crash is recovered (e.g. a `locked_at` timeout).
  - Whether a failed transfer (e.g. insufficient funds) marks the key `completed` with the error stored, or deletes the row.


## Sources
- Reetesh Kumar, "REST API Design: What is Idempotency?", Medium, 2024-02-20. https://medium.com/@reetesh043/rest-api-design-what-is-idempotency-18218e1ff73c
- Brandur Leach, "Designing robust and predictable APIs with idempotency", Stripe Blog, 2017-02-22. https://stripe.com/blog/idempotency
- J. Jena, S. Dalal, D. Tishkin, "The Idempotency-Key HTTP Header Field", IETF Internet-Draft draft-ietf-httpapi-idempotency-key-header-08, 2026-10-22 (work in progress). https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/

## Links
- Related: [[stage-1-requirements]]
- Planned notes (not merged yet): `acid-transactions`, `database-locking`, `input-validation-security`, `concurrency-testing`, `rest-api-design`

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-003](../../docs/adr/ADR-003-idempotency.md)
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
