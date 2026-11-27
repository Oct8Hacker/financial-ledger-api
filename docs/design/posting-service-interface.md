# Posting-service interface: proposal

- Status: **Proposal** for discussion (W3 posting service, W4 idempotency layer, W5 hash chain)
- Author: coDEmaVEriCK06, for Oct8Hacker (W3) and OmAghera (W5)
- Follows: [ADR-002](../adr/ADR-002-concurrency.md), [ADR-003](../adr/ADR-003-idempotency.md), [ADR-004](../adr/ADR-004-tamper-evidence.md)
- Goal: agree **who calls what, in which order, inside which transaction**, before W3, W4 and W5 start coding. Names below are suggestions; the boundaries and the order are what we need to agree. Where this page and an ADR disagree, the ADR wins.

## 1. One request, end to end

| # | Step | Owner | Transaction |
|---|---|---|---|
| 1 | Validate headers and body (400, 413, 415, 422 per IF-1 to IF-7). Nothing is stored. | W7 | none |
| 2 | **Claim** the Idempotency-Key: returns `Claimed`, `Replay`, `InProgress` (409), `PayloadMismatch` (422) or `Unavailable` (503). Takeover of an expired lease and re-claiming a vanished row happen inside `claim()` (ADR-003 §4.3, §5). | W4 | own short transaction |
| 3 | **Post** (only if `Claimed`): the posting transaction below, retried by ADR-002's rules | W3 | posting transaction, Read Committed |
| 4 | Respond with the outcome. On a 5xx after a **known rollback**, release the claim once, after the retry wrapper has given up. | W4 / W7 | own short transaction |

## 2. Inside the posting transaction (ADR-002 §3)

| # | Step | Owner |
|---|---|---|
| 0 | `SET LOCAL lock_timeout = '2s'` and `SET LOCAL statement_timeout = '5s'` | W3 |
| 1 | Lock account rows: `SELECT … WHERE id IN (:ids) ORDER BY id FOR UPDATE` (wallets, plus the funding account for deposits). A missing account is a business rejection (404): jump to step 8. | W3 |
| 2 | Lock the chain head (`LedgerChain.lockHead()`) | W5 |
| 3 | Look up `reference_id`. Existing with the same fingerprint → outcome **200 replay**, rendered from the original transaction (FR-2.12). Existing with a different fingerprint → **422**. Either way, jump to step 8. | W4 provides the lookup, W3 calls it |
| 4 | Business rules: currency, insufficient funds, and so on. A failure is a **business rejection**: jump to step 8. | W3 |
| 5 | Insert the `transactions` row (with `reference_id` and `request_fingerprint`) | W3 |
| 6 | Append the two ledger entries, **debit then credit**, each hashed over the previous hash (`LedgerChain.append(...)`) | W5 |
| 7 | Update both balances **relative to the stored value**: `UPDATE accounts SET stored_balance = stored_balance + :delta WHERE id = :id`, never a balance computed in Java. Then advance the chain head. | W3, then W5 |
| 8 | Build the response bytes, then **complete the key** with the guarded update (`owner_token`), **last**. 0 rows → `ClaimLostException`. | W7 renders, W4 completes |
| 9 | COMMIT | – |

Business rejections and reference replays for deposits and transfers commit too, with no transaction row, no entries, no balance change and no head movement (FR-2.10, FR-2.12).

**Reversals** (admin, no Idempotency-Key; ADR-002 §2): before step 1, read the original transfer with a plain `SELECT` (no lock), only to learn which two wallets to lock. Steps 0–2 as above. At step 3, check "already reversed" or "not a transfer" → 422. Steps 4–7 as above. Skip step 8. A rejected reversal stores nothing, and the transfer stays eligible (FR-4.6).

## 3. Interfaces (Java sketch)

```java
// W4: outside the posting transaction
interface IdempotencyService {
    // Takes over an expired lease internally (same fingerprint only) and
    // re-claims if the row vanished, at most 3 attempts, then Unavailable.
    ClaimResult claim(IdempotencyKey key, RequestFingerprint fp);   // method + path are inside fp (ADR-003 §2)

    // Guarded by owner_token. Called once, after the outer @Retryable gives up,
    // and only after a known rollback. 0 rows or a DB error: log and continue;
    // never throws to the caller (the lease then expires, ADR-003 §4.6).
    void release(Claim claim);
}
sealed interface ClaimResult permits Claimed, Replay, InProgress, PayloadMismatch, Unavailable {}
record Claimed(Claim claim) implements ClaimResult {}
record Claim(byte[] keyHash, UUID ownerToken, RequestFingerprint fp) {}

// W4: inside the posting transaction (Propagation.MANDATORY)
interface ReferenceIndex {
    // id + request_fingerprint + the transaction's fields; W7 renders the 200 from these.
    // There is no stored body: idempotency rows expire after 24 h, the reference_id doesn't.
    Optional<ExistingTransaction> find(String referenceId);
}
interface IdempotencyCompletion {
    void complete(Claim claim, StoredResponse response);   // throws ClaimLostException on 0 rows
}
record StoredResponse(int status, byte[] body, String location) {}   // ADR-003 §3; content type replayed per §4.3

// W5: inside the posting transaction (Propagation.MANDATORY)
interface LedgerChain {
    void lockHead();
    // created_at = Instant.now(clock).truncatedTo(MICROS), UTC; the same value is
    // persisted and hashed; no DEFAULT now() (ADR-004).
    List<ChainedEntry> append(List<NewEntry> entries);     // debit then credit
    void advanceHead(ChainedEntry last);
}

// W3: two beans, so there's no self-invocation.
// The outer bean carries @Retryable and must NOT be @Transactional, so each attempt
// is a fresh transaction. The inner bean is @Transactional(isolation = READ_COMMITTED).
interface PostingService {
    PostingOutcome post(PostingCommand command, Claim claim);
}
sealed interface PostingOutcome permits Posted, ReferenceReplay, BusinessRejection {}
```

`Propagation.MANDATORY` makes W4's completion and W5's append **fail loudly** if they're ever called outside the posting transaction.

## 4. Errors and retries (ADR-002 §4, ADR-003 §4)

| Error | Retried? | Response | Claim |
|---|---|---|---|
| Deadlock `40P01`, serialization `40001` | Yes: whole transaction, 3 attempts in total, same `Claim` | 503 if exhausted | Released once (known rollback) |
| Lock timeout `55P03`, statement timeout `57014` | **No** (see rule below) | 503 | Released |
| `ClaimLostException` (0-row guarded update) | **No** (not a `PessimisticLockingFailureException`) | Re-read key: 409, replay, or re-claim if the row is gone (max 3, then 503) | Not ours any more |
| `23505` on `reference_id` | No: a bug while the single chain head holds | 500, logged | Released |
| Connection lost **during COMMIT** (outcome unknown) | No | 503 (*proposed: ADR-003 §4.7 says only "do nothing"*) | **Kept**: a retry replays or takes over after the lease |

**Rule for 55P03.** Spring maps PostgreSQL `55P03` to `CannotAcquireLockException`, which extends `PessimisticLockingFailureException`. So ADR-002's `includes = PessimisticLockingFailureException.class` on its own **would retry a lock timeout**. (Checked in spring-jdbc 6.2.12; still to confirm on Spring 7.) The outer bean adds `excludes = CannotAcquireLockException.class`, or it retries by SQLState (`40P01`, `40001` only). ADR-002's lock-timeout test asserts "posted once, no second attempt".

## 5. Shared providers (SE-6 / NFR-14)

- `Clock`: one bean for `created_at` (W3, W5). Lease and `completed_at` timestamps use `now()` in SQL (ADR-003 §5); **W4 never injects `Clock`**.
- `LedgerKeyProvider`: loads `LEDGER_HMAC_KEY` (W5).
- `IdGenerator`: random UUIDv4 IDs (IF-6).

## 6. Decide in the meeting

1. **Response bytes inside the transaction.** A replay must be byte-identical, so the 201/4xx body has to be rendered **before** `complete()`, inside the posting transaction. Agree that W3 returns a `PostingOutcome` and W7's renderer turns it into a `StoredResponse` there.
2. **Where the `reference_id` query lives:** in W4 (`ReferenceIndex`, as above), or as plain W3 SQL with W4 owning only the rules?
3. **Who advances the head:** W5's `advanceHead(...)` called by W3 after the balance update (as above), or folded into `append(...)` with the balance update moved before it?
4. **Retry wrapper ownership:** W3 owns the outer `@Retryable` bean and the 55P03 exclusion; W4 and W5 code must never catch and swallow database exceptions.
5. **Test seams** for ADR-003's deterministic tests: a hook to pause *inside* the posting transaction, and one to fail after the balance update (TQ-2).
6. **Cleanup job** (expired keys, hourly) belongs to W4. Confirm it never touches ledger tables (LD-9).
7. **503 on unknown COMMIT outcome:** confirm, and add it to ADR-003 if agreed.
