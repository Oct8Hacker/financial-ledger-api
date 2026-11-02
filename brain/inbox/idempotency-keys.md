---
title: Idempotency Keys
type: research
author: Oct8Hacker
created: 2026-11-02
updated: 2026-11-02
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
- **Developer experience:** the client needs only one simple rule for every failure ("retry with the same key until it succeeds"), instead of guessing whether each failure is safe to retry. (Stripe)
- Implementation costs effort: storing keys and keeping them consistent needs planning, and idempotency should not be forced onto operations where it does not fit. (Kumar)

## How it applies to our project
- **FR-2:** a transfer is a POST and is *not* naturally idempotent (moving ₹100 twice is two transfers), so a state check is not enough. We need idempotency keys. Every money-moving endpoint (transfers, deposits) must **require** the `Idempotency-Key` header.
- **Error codes, following the IETF draft:**
  - **400** when the key is missing.
  - **422** when a key is reused with a different payload.
  - **409** when the same request arrives while the first is still running.

  Each error uses an RFC 9457 problem body, which matches the error format in our draft v1 scope.
- **Fingerprint (TQ-1):** store a fingerprint of the request body with each key and compare it on every retry. The draft allows a checksum of the whole payload. *Our choice, to confirm in an ADR:* a SHA-256 hash of the body.
- **Validate the key format** (e.g. require a UUID) before any lookup. This blocks the injection and guessing attacks the draft warns about, and gives us a "malformed key" negative test (TQ-4).
- **Composite lookup key:** the draft suggests combining the client's key with server-side client attributes. v1 has no per-user login, so *our idea, to confirm:* combine the key with the endpoint (and the source wallet), so the same key on two different operations cannot collide.
- **Publish our idempotency rules** (required header, key format, expiry, error codes) in the API documentation (SE-7). The draft says servers MUST do this.
- Store the key together with its fingerprint, status and stored response, and replay that response on a retry (see Decisions below).
- Save the key, the ledger entries and the stored response in **one database transaction**. Then a failure partway through (case 2) rolls everything back, and the retry safely starts over (FR-3, FR-4).
- Keys expire after **24 hours** (see Decisions below).
- **`simulate-transfer` skill and our tests:** retry with the same key and check that the balance changes only once. Any retry loop we write should use exponential backoff with jitter, not a fixed delay.
- **TQ-1 / TQ-4:**
  - Unit tests for fingerprint hashing and key handling.
  - Negative tests:
    - A missing key gets 400.
    - A malformed key gets rejected.
    - The same key with a different body gets 422.
    - Two concurrent requests with the same key: one 409, and the balance changes once.
- The article's example sends `"amount": 100` without saying what unit it is. Our API must state that amounts are integer minor units (TQ-6).

## Decisions
Proposed by Oct8Hacker after reviewing the sources. These are team decisions, not facts from the sources, and need confirming in the SRS and the idempotency ADR.

1. **The key check and the transfer are one atomic operation.** Checking the key, posting the ledger entries and saving the response all happen in a single locked database transaction, so two identical requests can never both run. This resolves the flagged Medium claim below. The locking details depend on `database-locking` and `acid-transactions`.
2. **Each stored key has a status**: `in_progress` or `completed`. A second request that finds `in_progress` gets 409, and one that finds `completed` gets the stored response replayed. So each stored key holds the key, the fingerprint, the status and the response.
3. **Keys live for 24 hours**, and this is published in our API documentation, as the IETF draft requires. The sources give no specific number; 24 hours is our choice.

## Open questions
- **Flagged claim (resolved by Decision 1):** the Medium article says idempotency "supports concurrency". On its own it does not: two identical requests could both run unless the key check and the transfer are atomic.
- **Time-based keys (for team discussion):** the IETF draft allows a server to *require* time-based keys so they can be purged on expiry, but gives no format. Do we want this, or a UUID plus a server-side `created_at` timestamp for expiry?
- Which fingerprint method: a hash of the raw body, or of selected fields? (A raw-body hash treats the same JSON with different spacing or key order as "different".)
- **Lock-and-wait or claim-first?** With Decision 1 as written (one locked transaction), a second identical request just waits for the lock and then gets the replayed response, so it never sees `in_progress` and never gets 409. The alternative is **claim first**:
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
