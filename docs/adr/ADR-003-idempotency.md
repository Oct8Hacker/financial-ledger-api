# ADR-003: Idempotency keys and reference IDs

## Status

Accepted

- Date: 2026-11-26 (proposed in [PR #34](https://github.com/Oct8Hacker/financial-ledger-api/pull/34), aligned in [PR #38](https://github.com/Oct8Hacker/financial-ledger-api/pull/38))
- Accepted: 2026-11-27, by team review in PR #41
- Amended: 2026-11-29, section 4 step 4 names ADR-001's (two-bean retry with an SQLState predicate, agreed in [PR #44](https://github.com/Oct8Hacker/financial-ledger-api/pull/44), recorded in PR #49)
- Owner: coDEmaVEriCK06
- Requirements: FR-1.8, FR-2.2 to FR-2.14, FR-3.3, IF-4, IF-7, IF-10, LD-6, LD-9, TQ-1, TQ-4, NFR-10, NFR-12, TBD-10, TBD-12

## Context

The SRS (v1.0) already fixes the behaviour; this ADR decides how it is built (TBD-10). What the SRS fixes:

- Transfers and deposits require an `Idempotency-Key` header (FR-2.2, FR-1.8). A missing key or a key that is not a UUID gets **400**, checked before any lookup (FR-2.2, IF-7).
- Each key is stored with a fingerprint of its request, a status (`in_progress` or `completed`) and the response, for **at least 24 hours** (FR-2.3, LD-6).
- A retry with the same key and payload after the first request finished replays the stored response with its original status code (FR-2.4). The same key with a different payload gets **422** (FR-2.5).
- **Claim-first:** a request whose key is still in progress gets **409 immediately**, whatever its payload (FR-2.8). At most one transaction posts per key (FR-2.9).
- Only the request that owns the key stores the result. **The ledger entries, the stored response and the `completed` status commit in one database transaction.** Business rejections (4xx decided after validation, e.g. insufficient funds) are stored and replayed. After a 5xx, the key is released only when the money movement is known to have rolled back (FR-2.10).
- Every transfer and deposit has a client-supplied `reference_id` (1 to 64 characters from `[A-Za-z0-9_-]`), unique forever across transfers and deposits (FR-2.11). A new key with an existing `reference_id` and the same payload gets **200** with the original transaction; a different payload gets **422** (FR-2.12). Clients can look a transfer up by `reference_id` (FR-2.14).
- Keys and `reference_id` values are globally unique, because there is no caller identity (FR-2.13).
- TQ-1 requires unit tests for idempotency key hashing: the stored record holds a hash of the key and a separate fingerprint of the payload, and the two are not interchangeable.

Left open by the SRS: how the key is claimed, how a key stuck `in_progress` after a crash is recovered, how the key and the payload are hashed, and how expired keys are removed ([Idempotency keys](../../brain/resources/idempotency-keys.md), Open questions).

ADR-001 decides PostgreSQL 18 and Spring Boot 4.2, with money-moving `@Transactional` methods retried on deadlock, 3 attempts in total, then 503 ([ADR-001](ADR-001-technology-stack.md)).

**Decision drivers:** exactly one posting per key under any concurrency; no lost responses; no key that stays blocked forever; simple to test; follows the IETF Idempotency-Key draft where the SRS does not decide.

**Considered options:**

1. **Claim row committed first, then the posting transaction (claim-first)**, as required by FR-2.8. A `UNIQUE` key column makes the claim atomic at any isolation level ([Isolation levels](../../brain/resources/isolation-levels.md)).
2. **Lock-and-wait** (key check and posting in one locked transaction): a duplicate waits and then gets the replay, so it never sees 409. Rejected: it contradicts FR-2.8.
3. **Stuck-key recovery options:** (a) a lease (`locked_until`) that another request may take over after it expires; (b) a background job that deletes stale claims; (c) manual cleanup. (a) is chosen; see the Decision.

## Decision

We will claim each `Idempotency-Key` in its own short transaction (a row keyed by the key's hash, with status `in_progress`, a random `owner_token` and a 30-second lease), then post the money movement and complete the key in one posting transaction guarded by that `owner_token`, with a permanent `UNIQUE` `reference_id` as a second layer, because this gives exactly one posting per key under any concurrency, never loses a stored response, lets a key stuck after a crash recover without manual cleanup, and keeps the immediate 409 that FR-2.8 requires. Lock-and-wait (option 2) was not selected because a duplicate would wait instead of getting 409, which contradicts FR-2.8.

### 1. Key format and key hash

- The header value is parsed as a UUID (any version, case-insensitive). The IETF draft writes the value as a quoted string (`Idempotency-Key: "<uuid>"`), so surrounding double quotes are removed first; the bare form is accepted too ([Idempotency keys](../../brain/resources/idempotency-keys.md)). Anything else, or a missing header, gets **400** before any database access. The API documentation tells clients to use random version-4 UUIDs.
- The key is normalised to lowercase canonical form, and the stored identifier is `key_hash = SHA-256(normalised key)` (32 bytes). Plain SHA-256 is enough: the key is random and not a secret, and the hash only keeps raw keys out of the table (TQ-1, LD-6). Keys are never logged (stricter than NFR-10, which covers failure logs).

### 2. Request fingerprint

- `fingerprint = SHA-256(canonical request)`, computed **after** validation, so only documented fields can be present (IF-4).
- Canonical request, UTF-8, one item per line: the HTTP method, the path with its path parameters (e.g. `POST /v1/wallets/<wallet-id>/deposits`), then every body field as `name=value`, **sorted by field name**. UUIDs are lowercase, amounts are base-10 integers, currencies uppercase.
- A hash of the raw body is rejected: the same JSON with different spacing or field order would count as a different payload ([Idempotency keys](../../brain/resources/idempotency-keys.md), Open questions).
- The same function computes the `request_fingerprint` stored on each transaction for the `reference_id` comparison (section 6), so "same payload" means the same thing for both layers.

### 3. Tables (PostgreSQL)

`idempotency_keys`:

| Column | Type | Notes |
|---|---|---|
| `key_hash` | `bytea` (32), primary key | uniqueness makes the claim atomic |
| `fingerprint` | `bytea` (32) | from section 2 |
| `status` | `text` | `in_progress` or `completed` (`CHECK`) |
| `owner_token` | `uuid` | random value per claim; only the owner may complete or release |
| `locked_until` | `timestamptz` | claim lease (section 5) |
| `response_status` | `smallint`, null until completed | |
| `response_body` | `text`, null until completed | stored as the exact bytes sent, so a replay is byte-identical |
| `response_location` | `text`, null | the `Location` header of a 201, so a replay returns it too |
| `created_at`, `completed_at` | `timestamptz` | `created_at` drives expiry |

`transactions` (owned by [ADR-002](ADR-002-concurrency.md) / the schema) gains `reference_id text UNIQUE` (deposits and transfers) and `request_fingerprint bytea`. Reversals have no `reference_id`.

The idempotency table is not ledger data, so the app role may `UPDATE` and `DELETE` it; the ledger stays append-only (FR-4.1, ADR-001).

### 4. Request flow

1. **Validate** the header (400) and the body (400/413/415/422 per IF-1 to IF-5). Validation failures are not stored and do not use up the key.
2. **Claim** (own short transaction, using the request’s shared budget): `INSERT ... ON CONFLICT (key_hash) DO NOTHING` with `status = in_progress`, a new `owner_token` and `locked_until = now() + lease`. Commit.
3. **If the insert did nothing or the insert budget is already exhausted,** read the existing row:
   - `completed` and same fingerprint → replay `response_status`, `response_body` and `response_location`, with the content type that matches the status (`application/json`, or `application/problem+json` for a stored 4xx) (FR-2.4);
   - `completed` and different fingerprint → **422** `idempotency-key-reused` (FR-2.5);
   - `in_progress` with an unexpired lease → **409** `idempotency-request-in-progress`, for any payload (FR-2.8);
   - `in_progress` with an expired lease → stuck-key recovery (section 5);
   - **no row** (the owner released its claim after a 5xx (step 6), or the expiry job removed it, between the insert and this read) → go back to step 2 and claim again. A missing row means no request currently owns the key. Expiry can remove a completed key while its posting remains. The permanent `reference_id` check still applies before creating a new posting (section 6). Allow at most three insert attempts per request, including the initial insert. If the row is missing and another insert would exceed the budget, answer **503** (temporary failure, as for exhausted retries) so the client retries later with the same key. Not 409, which the SRS reserves for a key still in progress (FR-2.8).

   None of these changes the existing row (FR-2.8, FR-2.10).
4. **Post** (ADR-001's two beans: the outer, non-transactional `@Retryable` bean, which retries only SQLState `40P01` and `40001` (ADR-002 section 4), calls the inner `@Transactional` posting method once per attempt, at PostgreSQL's default **Read Committed** level): lock the account rows (wallets, plus the funding account for deposits) in ascending ID order ([ADR-002](ADR-002-concurrency.md)), then the chain head (ADR-004), then look up `reference_id` (section 6) and, only if it is new, check the business rules (balance, currency, wallet state), and only then insert the `transactions` row, the ledger entries and the balances. Finally, in the **same** transaction:

   `UPDATE idempotency_keys SET status = 'completed', response_status = ?, response_body = ?, response_location = ?, completed_at = now() WHERE key_hash = ? AND owner_token = ? AND status = 'in_progress'`

   If this updates 0 rows, throw a dedicated `ClaimLostException` so the whole posting rolls back (FR-2.10). It carries no SQLState `40P01` or `40001`, so the outer `@Retryable` predicate does not retry it. W3 creates one `ClaimBudget` for the request and passes it to the initial claim and every recovery call after rollback. Across those calls, allow at most three insert attempts, including the initial insert, and three guarded takeover updates. Reread the key row after losing ownership and apply the normal claim rules: replay a completed response with the same fingerprint, return **422** for a completed row with a different fingerprint, or return **409** for an in-progress row with a live lease or a different fingerprint. Return **503** only if the observed row still requires an insert or guarded takeover whose budget is exhausted. W3 skips release because it has lost ownership.
5. **Business rejection:** any 4xx decided inside the posting transaction, after validation, including **404** for an unknown wallet or funding account and every **422** business rule (insufficient funds, currency mismatch, `reference_id` conflict, …), is stored as the key's `completed` response with the guarded `UPDATE` from step 4, and the transaction commits. Nothing is posted (FR-2.10).
6. **Server error** with a known rollback: database errors from posting propagate to W3. After the posting transaction has rolled back and the retry wrapper has finished, W3 calls release once. In a separate transaction, release deletes only the row matching `key_hash` and `owner_token` with status `in_progress`. A zero-row result logs and returns. A database or transaction failure is handled outside the release transaction so it can roll back. Release logs without key material and returns without masking the posting error. The lease allows recovery if the claim remains (FR-2.10, FR-3.3).
7. **Unknown outcome** (the connection drops during `COMMIT`): do nothing. Because the ledger entries and `completed` commit together, either the row is `completed` (a retry replays it) or it is still `in_progress` with no money moved, and the lease expires. The API answers **503**, so the client retries with the same key (agreed in PR #44). That retry replays the stored response if the commit went through, or takes over the claim after the lease expires (section 5) if it did not. Until the lease expires, a retry gets 409 (step 3), as for any key in progress.

### 5. Stuck keys: lease and takeover

- Because of step 4, **a row that is still `in_progress` never has committed ledger entries.** So once its lease has expired it is safe to take over.
- Takeover is one statement: `UPDATE idempotency_keys SET owner_token = ?, locked_until = now() + lease WHERE key_hash = ? AND fingerprint = ? AND status = 'in_progress' AND locked_until < now()`. A lease equal to SQL `now()` is live. If the update affects 1 row, this request becomes the owner and continues at step 4. The request allows at most three guarded takeover updates across the initial claim and all recovery calls. After every zero-row update, including the third, reread and apply step 3. If the final reread still finds an eligible row, return **503** without a fourth update. A vanished row still uses the separate three-attempt insert budget in step 3.
- FR-2.8's 409 applies while the claim's lease is live. Recovering a key left `in_progress` after a crash is delegated to this ADR by the SRS (FR-2 rationale, TBD-10); the takeover is that recovery, and it changes the record only after the lease has expired.
- Only a request with the **same fingerprint** can take over. A different payload on a stale key still gets **409**, because the key is still `in_progress` (FR-2.8); the row is removed by the expiry job (section 7).
- A slow original owner that wakes up later fails its guarded `UPDATE` in step 4 and rolls back, so the key never posts twice (FR-2.9).
- **Correctness does not depend on the lease length.** Even if a lease expires while the original owner is still posting, the `owner_token` guard in step 4 lets only one of them commit. The lease only decides how long duplicates of a crashed request keep getting **409**, and how often a slow but healthy request is taken over and wasted.
- Lease: **30 seconds**, a tuning choice. [ADR-002](ADR-002-concurrency.md)'s `lock_timeout` (2 s) and `statement_timeout` (5 s) bound each lock wait and each statement, not the whole request ([ADR-002](ADR-002-concurrency.md), section 4), so there is no hard worst-case posting time to size the lease against. Whether 30 s is long enough to avoid taking over healthy requests is checked in the load test (TBD-12). Correctness never depends on it, because the `owner_token` guard prevents a second commit.
- All lease times use the database clock (`now()`), never the application's clock, so clock differences between app instances cannot shorten or stretch a lease.

### 6. `reference_id`

- Inside the posting transaction, **after** the chain-head lock and before inserting anything: `SELECT ... FROM transactions WHERE reference_id = ?`. Inserting the `transactions` row only after the head lock matters: a unique index acts as a hidden lock. If one posting inserted a `reference_id` and then waited for the head, while the head holder inserted the same `reference_id`, the two would deadlock. The lookup runs **before** any business rule, so a replay of an existing transaction is never turned into a 422 because the sender's balance or wallets have changed since (FR-2.12).
  - Not found → post as normal.
  - Found, same `request_fingerprint` → store and return **200** with the original transaction; post nothing (FR-2.12).
  - Found, different fingerprint → store and return **422** `reference-id-reused` (FR-2.12).
- Race: two different keys with the same `reference_id` cannot both pass the `SELECT`. ADR-004's single global chain-head lock is held until commit and the `SELECT` runs after it, so the second posting waits for the first to commit, and its `SELECT` (a fresh snapshot under Read Committed) then finds the committed original. If ADR-004 ever moves to more than one chain head, the unique index becomes the real guard again and this section must be revisited.
- The `UNIQUE` index on `reference_id` stays as a safety net that should never fire in normal operation. If it ever does (unique violation, SQLState `23505`, Spring's `DuplicateKeyException`), that is a bug: the request rolls back, the error is logged, and the API returns **500**, matching [ADR-002](ADR-002-concurrency.md) (section 2). It is not retried.
- `GET /v1/transfers?reference_id=...` reads the same column (FR-2.14).

### 7. Expiry

- A scheduled job (Spring `@Scheduled`, hourly) deletes rows with `created_at < now() - interval '24 hours'`, both `completed` rows and abandoned `in_progress` rows (which never moved money). Keys are therefore kept between 24 and 25 hours, meeting "at least 24 hours" (FR-2.3, LD-9). The API documentation publishes "24 hours".
- After expiry, the permanent `reference_id` still prevents a second money movement ([Idempotency keys](../../brain/resources/idempotency-keys.md), Decision 4).

### 8. Errors

All as RFC 9457 problem details (IF-10), with type URIs relative to the API:

| Status | Type | When |
|---|---|---|
| 400 | `/problems/idempotency-key-missing` | no header (FR-2.2) |
| 400 | `/problems/idempotency-key-malformed` | not a UUID (FR-2.2, IF-7) |
| 409 | `/problems/idempotency-request-in-progress` | same key still running (FR-2.8) |
| 422 | `/problems/idempotency-key-reused` | completed key, different payload (FR-2.5) |
| 422 | `/problems/reference-id-reused` | existing `reference_id`, different payload (FR-2.12) |
| 503 | `/problems/idempotency-claim-unavailable` | claim insert or takeover budget exhausted (§4.3, §5). Omit `Location` and `Retry-After`. |

The OpenAPI document (SE-7, NFR-12) lists them. It also documents the `Idempotency-Key` header, its UUID format, the 24-hour retention (which FR-2.3 requires to be published in the API documentation), and what 409 and 422 mean.

## Consequences

- Exactly one posting per key, even when a claim is taken over, because completion is guarded by `owner_token` in the posting transaction.
- Every money-moving request costs one extra short transaction (the claim) and one extra row write.
- Stuck keys clear themselves after 30 seconds for a retry with the same payload; no manual cleanup.
- A stuck key retried with a **different** payload keeps getting **409** until the expiry job removes the row, which can take up to about 25 hours (FR-2.8 gives 409 for an in-progress key whatever its payload). Clients must not reuse a key for a new request, so this only affects misbehaving clients.
- The idempotency table grows with traffic for 24 hours only; the hourly job keeps it small.
- Lock order: the posting transaction touches the key row **last** (the guarded `UPDATE`), after the account rows (wallets, plus the funding account for deposits) in ascending ID order ([ADR-002](ADR-002-concurrency.md)) and the chain head (ADR-004), and inserts the `transactions` row only after the head lock (section 6). The claim and takeover statements touch only the key row, so they cannot form a lock cycle with a posting transaction.
- **Isolation level:** ADR-003 requires postings to run at Read Committed; the isolation level itself is decided by the concurrency ADR ([ADR-002](ADR-002-concurrency.md), TBD-9). The guarded `UPDATE` in step 4 relies on PostgreSQL re-checking its `WHERE` clause against the newest row version after a wait, so a takeover gives "0 rows" and a clean rollback. Under Repeatable Read, the same situation raises a serialization error (`40001`) instead, which would use up ADR-001's retries and return 503 ([Isolation levels](../../brain/resources/isolation-levels.md), [Database locking](../../brain/resources/database-locking.md)).
- `simulate-transfer` (SK-1.3) can show a retry with the same key replaying the stored 201.

**Confirmation:** planned tests, not yet written or run.

- Unit (TQ-1): key normalisation and hash (quoted, bare and uppercase forms give the same hash); fingerprint is stable for reordered fields and different spacing, and changes when any field changes; the key hash and the fingerprint of the same input differ.
- Negative (TQ-4): missing key → 400; `not-a-uuid` → 400 with no database read; same key, different amount → 422 and the original record unchanged; same key, different source wallet → 422.
- Concurrency (FR-2.8, FR-2.9): hold the first request inside the posting transaction (test hook / latch, released well within the 30 s lease), send N duplicates with the same key → all N get 409 and the key row is unchanged; release → the first returns 201; a duplicate sent after that gets the replayed 201. Separately, N requests started together with no hold → each response is 201 or 409, every 201 body is identical, and exactly one debit/credit pair is posted.
- Replay (FR-2.4): retry after a stored 201 → same body and status; retry after a stored 422 (insufficient funds) → same 422, even if funds have since arrived.
- Lost response: commit a transfer, drop the response, retry with the same key → original transfer ID, one debit/credit pair.
- Takeover: claim a key, stop before posting, wait past the lease, retry → it posts once; the original owner's late completion fails and rolls back, and the original request answers 409 or the replay, never a 5xx.
- Replay headers: a replayed 201 has the same `Location` header and content type as the original.
- 5xx release: force a failure inside the posting transaction → claim deleted, retry with the same key succeeds once.
- Released claim: a duplicate's insert conflicts, then the owner fails and deletes its claim before the duplicate reads the row (forced with a test hook) → the duplicate claims again and posts once; never a 500 or a null-row error. Same for a row removed by the expiry job. If the row is forced missing on all 3 attempts → 503, nothing posted.
- W3 acceptance (FR-2.10): force the guarded completion to lose ownership on multiple posting attempts, then leave the key row missing after each rollback. Verify 503 at insert-budget exhaustion, no fourth insert, and no committed posting (transaction or ledger entries), balance change, or chain-head advance.
- `reference_id`: new key, same `reference_id` and payload → 200 with the original; different payload → 422; two new keys racing with one `reference_id` → one 201 and one 200, one posting; new key, same `reference_id` and payload after the sender's balance has dropped below the amount → still 200 with the original, no 422.
- Expiry: a row older than 24 hours is deleted by the job; a newer row is kept.

**Revisit when:** callers get their own identity (keys would then be scoped per caller), or the 30-second lease proves too short or too long under load.

### Open questions for the team

1. Lease length (30 s proposed): [ADR-002](ADR-002-concurrency.md)'s 2 s `lock_timeout` and 5 s `statement_timeout` apply per wait and per statement, not per request ([ADR-002](ADR-002-concurrency.md), section 4), so they give no hard worst case. Check the 30 s against measured posting times in the load test (TBD-12). Correctness does not depend on it: the `owner_token` guard prevents a second commit.
2. Should a replayed response carry a marker header (for example `Idempotent-Replayed: true`)? The IETF draft does not define one.
3. Hourly cleanup, or every 15 minutes?

## References

- [Idempotency keys](../../brain/resources/idempotency-keys.md)
- [Isolation levels](../../brain/resources/isolation-levels.md)
- [Database locking](../../brain/resources/database-locking.md)
- [Input validation and security](../../brain/resources/input-validation-security.md)
- [ADR-001: Technology stack](ADR-001-technology-stack.md)
- [ADR-002: Concurrency control for money movements](ADR-002-concurrency.md)
- [SRS v1.0, docs/SRS_Final.pdf](../SRS_Final.pdf): FR-1.8, FR-2.2 to FR-2.14, FR-3.3, IF-4, IF-7, IF-10, LD-6, LD-9, TQ-1, TQ-4, NFR-10, NFR-12, TBD-9, TBD-10, TBD-12
