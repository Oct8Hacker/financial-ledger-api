# Posting-service interface

- Status: **Agreed** (PR #44) (W3 posting service, W4 idempotency layer, W5 hash chain)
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

Admin reversals skip steps 2 and 4 of this table and call `PostingService.reverse()` directly (§2, §3).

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
| 8 | W3 builds the `PostingOutcome` and calls W7's `ResponseRenderer` inside the transaction, passes that `StoredResponse` to `complete()` (guarded update on `owner_token`, **last**; 0 rows → `ClaimLostException`), and returns the same `StoredResponse`. | W3 builds, W7 renders, W4 completes |
| 9 | COMMIT | – |

The step 2 head lock is held until COMMIT, and steps 0–9 run in one transaction, so a failed balance update or a lost claim rolls back the entries and the head together (confirmed for ADR-004 by OmAghera).

Business rejections and reference replays for deposits and transfers commit too, with no transaction row, no entries, no balance change and no head movement (FR-2.10, FR-2.12).

**Reversals** (admin, no Idempotency-Key; ADR-002 §2): the plain `SELECT` (no lock) of the original runs first inside the reversal transaction, before step 1, only to learn which two wallets to lock. If no such transaction exists, the answer is **404** (IF-6; status table: "Unknown wallet, user or transfer"): store nothing, lock nothing. Reading the wallet ids without a lock is safe because transaction rows are immutable (FR-4.1, FR-4.2). Steps 0–2 as above. At step 3, check "already reversed" or "not a transfer" → 422; because this check runs after the head lock, it also catches two concurrent reversals: the second sees the first's committed reversal (FR-4.4). Steps 4–7 as above. At step 8, W7 renders the response; there is no `complete()`. A rejected reversal stores nothing, and the transfer stays eligible (FR-4.6).

**Response boundary.** For all three outcomes (201 posted, 200 reference replay, 4xx business rejection) the HTTP layer writes the returned `StoredResponse`'s status, body bytes and `Location` exactly as stored, after COMMIT, and never serializes the outcome again, so the first response and every replay are byte-identical (ADR-003). A new key that resolves to an existing `reference_id` stores that 200 under the new key and replays it later. 5xx responses after a rollback store nothing and are rendered by W7 outside the transaction.

## 3. Interfaces (Java sketch)

```java
// W4: outside the posting transaction
interface IdempotencyService {
    // W3 creates one budget and passes it to the initial claim and every recovery call (§6).
    ClaimResult claim(IdempotencyKey key, RequestFingerprint fp, ClaimBudget budget);   // method + path are inside fp (ADR-003 §2)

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

// W7: inside the posting transaction (Propagation.MANDATORY)
interface ResponseRenderer {
    StoredResponse render(PostingOutcome outcome);
}

// W5: inside the posting transaction (Propagation.MANDATORY)
interface LedgerChain {
    void lockHead();
    // created_at = Instant.now(clock).truncatedTo(MICROS), UTC; the same value is
    // persisted and hashed; no DEFAULT now() (ADR-004). Captured once per entry;
    // hashed as UTC with exactly six fractional digits and a final Z.
    // Debit then credit; debit's predecessor is the locked head, credit's is the debit.
    List<ChainedEntry> append(List<NewEntry> entries);
    void advanceHead(ChainedEntry last);
}

// W3: two beans, so there's no self-invocation.
// The outer bean carries @Retryable with an SQLState predicate (40P01, 40001)
// and must NOT be @Transactional, so each attempt is a fresh transaction.
// The inner bean is @Transactional(isolation = READ_COMMITTED).
interface PostingService {
    StoredResponse post(PostingCommand command, Claim claim);

    // No Idempotency-Key, no Claim, no complete(). Same outer retry bean with the
    // SQLState predicate and the same inner READ_COMMITTED transaction, lock order
    // and LedgerChain calls as post().
    StoredResponse reverse(ReversalCommand command);
}
// W3's internal result type; W7 renders it inside the transaction.
sealed interface PostingOutcome permits Posted, ReferenceReplay, BusinessRejection {}
```

`Propagation.MANDATORY` makes W4's completion and W5's append **fail loudly** if they're ever called outside the posting transaction.

## 4. Errors and retries (ADR-002 §4, ADR-003 §4)

| Error | Retried? | Response | Claim |
|---|---|---|---|
| Deadlock `40P01`, serialization `40001` | Yes, chosen by SQLState (see rule below): whole transaction, 3 attempts in total, same `Claim` | 503 if exhausted | Released once (known rollback) |
| Lock timeout `55P03`, statement timeout `57014` | **No** (not `40P01`/`40001`, see rule below) | 503 | Released |
| `ClaimLostException` (0-row guarded update) | **No** | After rollback, W3 calls `claim()` again and applies the normal claim outcomes, including replay, 409, 422, and 503 on budget exhaustion, using the same request budget (§6) | Ownership lost. Skip release. |
| `23505` on `reference_id` | No: a bug while the single chain head holds | 500, logged | Released |
| Connection lost **during COMMIT** (outcome unknown) | No | 503 (agreed, PR #44; to be added to ADR-003) | **Kept**: a retry replays or takes over after the lease |

**Rule for 55P03.** On our version, spring-jdbc 7.1.0, `SQLStateSQLExceptionTranslator` has no `55P03` mapping, so a lock timeout is not a `PessimisticLockingFailureException` and isn't retried. But Spring maps `40001` to `CannotAcquireLockException`, so `excludes = CannotAcquireLockException.class` would wrongly stop `40001` retries. **Decided (Oct8Hacker, PR #44):** the outer bean retries by SQLState through `@Retryable`'s `predicate`: it retries only when the `SQLException` in the cause chain has SQLState `40P01` or `40001`, so the rule holds whatever exception class Spring uses. ADR-002 §4 will state this. ADR-002's lock-timeout test asserts "posted once, no second attempt".

## 5. Shared providers (SE-6 / NFR-14)

- `Clock`: one `Clock.systemUTC()` bean in shared configuration, used by W3 and W5, for `created_at`. Lease and `completed_at` timestamps use `now()` in SQL (ADR-003 §5); **W4 never injects `Clock`**.
- `LedgerKeyProvider`: loads `LEDGER_HMAC_KEY`; owned by W5 (confirmed).
- `IdGenerator`: random UUIDv4 IDs (IF-6).

## 6. Decisions

1. **Response bytes inside the transaction:** **Agreed (Oct8Hacker, PR #44).** A replay must be byte-identical, so the 201/200/4xx body is rendered **before** `complete()`, inside the posting transaction: W3 builds a `PostingOutcome`, W7's `ResponseRenderer` turns it into a `StoredResponse` there, and `post()` returns that same `StoredResponse`, which the HTTP layer writes unchanged after COMMIT (§2, response boundary). Boundary clarified by OmAghera.
2. **Where the `reference_id` query lives:** **Decided (Oct8Hacker, PR #44).** In W4, as `ReferenceIndex` (§3); W3 calls it.
3. **Who advances the head:** **Decided (OmAghera, PR #44).** `lockHead()`, `append(entries)` and `advanceHead(last)` stay separate; W3 calls all three inside its posting transaction. `append` uses the locked head as the debit's predecessor and the debit hash as the credit's predecessor. W3 passes the final chained entry (the credit) to `advanceHead`, which writes its sequence and hash to the head.
4. **Retry wrapper ownership:** **Decided (Oct8Hacker, PR #44).** W3 owns the outer `@Retryable` bean with the SQLState predicate (§4). Database errors from work inside the posting transaction propagate to W3. After a known rollback and once posting retries are finished, W3 calls release once. Release runs in a separate transaction, logs a zero-row result or a failure without key material, and returns. It handles failures outside its transaction so that transaction can roll back and the original posting error remains available to the caller.
5. **Test seams** for ADR-003's deterministic tests: **Decided (Oct8Hacker, PR #44).** Three hooks: after the claim and before posting (lease expiry); inside the posting transaction after the head lock (409 test); after the balance update (TQ-2).
6. **Cleanup job** (expired keys, hourly): **Agreed (Oct8Hacker, PR #44).** It belongs to W4 and never touches ledger tables (LD-9).
7. **503 on unknown COMMIT outcome:** **Agreed (Oct8Hacker, PR #44).** Respond 503 and keep the claim; to be added to ADR-003.
8. **W4 claim budgets (FR-2.8, FR-2.9).** W3 creates one `ClaimBudget` per request and reuses it after each `ClaimLostException`. W4 allows up to three inserts (including the initial insert) and three guarded takeover updates across all calls. After a zero-row write or when the insert budget is already exhausted, read the row and apply the normal rules. A completed row yields replay or 422. A live lease or an in-progress row with a different fingerprint yields 409. Only return `Unavailable` (503) when the row is missing and the insert budget is exhausted, or when a matching expired row requires a takeover and the takeover budget is exhausted. A lease equal to the transaction’s SQL `now()` is live.
