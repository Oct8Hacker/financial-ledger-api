# ADR-002: Concurrency control for money movements

## Status

Accepted

- Date: 2026-11-26 (proposed in [PR #37](https://github.com/Oct8Hacker/financial-ledger-api/pull/37), aligned in [PR #40](https://github.com/Oct8Hacker/financial-ledger-api/pull/40))
- Accepted: 2026-11-27, by team review in PR #41
- Amended: 2026-11-28, section 4: deadlocks and serialization failures are retried by SQLState, not by exception class, through ADR-001's two-bean retry (agreed in [PR #44](https://github.com/Oct8Hacker/financial-ledger-api/pull/44))
- Owner: Oct8Hacker
- Requirements: FR-1.9 to FR-1.11, FR-2.10, FR-2.12, FR-3.1 to FR-3.5, FR-4.4 to FR-4.6, NFR-1, NFR-2, NFR-5, TQ-2, TQ-4, TBD-9

## Context

The final SRS (v1.0, [`docs/SRS_Final.pdf`](../SRS_Final.pdf)) fixes the behaviour; this ADR decides the locking strategy and isolation level for money movements (TBD-9). What the SRS fixes:

- **FR-3.1:** concurrent deposits, transfers and reversals on the same wallet give the same final balances as running them one after another in some order; no update is lost.
- **FR-3.2:** the balance check and the balance updates of a transaction are atomic; concurrent debits never overdraw a customer wallet.
- **FR-3.3:** a transaction that fails at any point leaves no ledger entries, no balance changes and no stored success response (TQ-2).
- **FR-3.4:** concurrent transfers in opposite directions between the same two wallets all complete or are rejected cleanly; none is left blocked or fails on a deadlock the server could have retried.
- **FR-3.5:** concurrent ledger inserts keep the tamper-evidence chain linear.
- **FR-1.11:** a customer wallet never goes below zero; only funding accounts may be negative. **FR-4.4:** a transfer is reversed at most once, even by two concurrent requests. **FR-4.6:** a reversal whose original recipient no longer has the money is rejected with 422 and posts nothing.
- **NFR-5:** integrity rules are also enforced by the database where possible.
- Acceptance examples (FR-3): a wallet holding INR 100 with two concurrent INR 80 transfers → exactly one succeeds, the other gets 422, final INR 20; two concurrent INR 30 → both succeed, final INR 40; ten concurrent INR 30 → exactly three succeed, final INR 10.

Already decided by the merged ADRs, which this ADR must fit:

- [ADR-001](ADR-001-technology-stack.md): PostgreSQL 18, Spring Boot 4.2, explicit SQL with `JdbcClient`; each money movement runs in an inner `@Transactional` bean, called once per attempt by an outer, non-transactional `@Retryable` bean that retries only deadlock `40P01` and serialization failure `40001` (section 4), 3 attempts, then 503; business rejections commit as a normal outcome.
- [ADR-003](ADR-003-idempotency.md): the key is claimed in its own short transaction with a 30-second lease; the posting transaction completes it with an owner-guarded `UPDATE` as its **last** lock; postings run at Read Committed; the `transactions` row is inserted only after the chain-head lock. ADR-003 asks this ADR to confirm the isolation level and a lock timeout that fits the lease.
- [ADR-004](ADR-004-tamper-evidence.md): one global `chain_head` row, locked by every posting and held until commit. ADR-004 proposes the shared order "affected accounts in ascending UUID order, then the chain head, then the guarded idempotency update" and asks this ADR to review original-transfer locks, uniqueness checks and implicit foreign-key locks before that order is endorsed.
- [Stage 2 design](../design.md): one `ACCOUNT` entity (`id`, `currency`, `stored_balance`, `account_type`, `created_at`) specialized as `WALLET` or `FUNDING_ACCOUNT`, here the `accounts` table; `TRANSACTION.original_transfer_id` is a nullable `UNIQUE` foreign key, so a transfer has at most one reversal.

**Decision drivers:** no lost update and no overdraft under any interleaving; no deadlock between any two money movements; one lock order that every path follows; postings that stay correct even if they outlive ADR-003's 30-second lease; simple to explain and to test.

**Considered options:**

1. **Pessimistic row locks at Read Committed:** lock every account a posting changes with `SELECT ... FOR UPDATE` in a fixed order, then check and update. A `FOR UPDATE` that had to wait re-reads the newest committed row, so the balance check always sees the latest balance ([Database locking](../../brain/resources/database-locking.md)).
2. **Serializable (or Repeatable Read) with retries:** simpler to reason about, but every posting must be ready to retry on `40001`, and a row changed while waiting raises `40001` instead of returning the newest version, which would also break ADR-003's guarded update ([Isolation levels](../../brain/resources/isolation-levels.md), ADR-004).
3. **Optimistic locking** (a version column or a conditional `UPDATE ... WHERE stored_balance >= :amount`): the FR-3 case, many transfers on one wallet, would keep failing and retrying ([Database locking](../../brain/resources/database-locking.md)).

## Decision

We will run every money movement at **Read Committed** with **pessimistic row locks taken in one global order** (accounts in ascending ID order, then the chain head, then the idempotency row), check balances only on locked rows, and rely on the database's constraints as a safety net. Option 1 meets every driver; options 2 and 3 add retries in exactly the case FR-3 is about.

### 1. Isolation level

Every posting transaction (deposit, transfer, reversal) runs at PostgreSQL's default **Read Committed**, declared explicitly (`@Transactional(isolation = READ_COMMITTED)`) so a configuration change cannot alter it. Write skew cannot occur in this version: the only balance rule is per account, and every account a posting changes is locked first ([Isolation levels](../../brain/resources/isolation-levels.md)). Reconciliation keeps its own read-only Repeatable Read snapshot (FR-5.6, [Reconciliation](../../brain/resources/reconciliation.md)).

### 2. The global lock order

Every posting takes its locks in this order, and only in this order:

| # | Lock | How | Taken by |
|---|---|---|---|
| 1 | Every account the posting changes | one statement: `SELECT id, account_type, currency, stored_balance FROM accounts WHERE id IN (:ids) ORDER BY id FOR UPDATE` | deposits (wallet and funding account), transfers (two wallets), reversals (the original's two wallets) |
| 2 | The chain head | `SELECT last_seq, last_hash FROM chain_head WHERE id = 1 FOR UPDATE` ([ADR-004](ADR-004-tamper-evidence.md)) | every posting |
| 3 | The idempotency row | the owner-guarded `UPDATE` at the end ([ADR-003](ADR-003-idempotency.md)) | deposits and transfers |

ADR-003's claim and takeover statements run in their own short transactions that touch only the key row and commit before lock 1, so they hold nothing a posting waits for.

This endorses ADR-004's proposed order. The review it asked for:

- **Original transfer (reversals):** a reversal reads the original transfer with a plain `SELECT` (no lock) only to learn which two wallets to lock; transaction rows are never updated, so the read cannot be stale. It locks no transaction row. Two concurrent reversals of the same transfer both take locks 1 and 2 in order, so the second waits on the chain head; after the first commits, the second's check (below) sees the committed reversal and returns 422 (FR-4.4).
- **Uniqueness checks:** the `reference_id` lookup and the "already reversed" lookup (`original_transfer_id`) run after lock 2, and the `transactions` row is inserted only after lock 2 (ADR-003). Because every posting holds the chain head until commit, no two postings can be waiting on each other's uncommitted unique-index entries. The `UNIQUE` constraints on `reference_id` and `original_transfer_id` stay as the safety net (NFR-5); a violation there means a bug and returns 500.
- **Implicit foreign-key locks:** inserting a `ledger_entries` row takes `FOR KEY SHARE` on its `accounts` and `transactions` rows. The account rows are already held `FOR UPDATE` by the same transaction, and the `transactions` row is its own new row. A reversal's `original_transfer_id` takes `FOR KEY SHARE` on the original transaction row; nothing ever locks transaction rows for update, so it never waits. No foreign-key lock can extend the order above.
- **Opposite directions (FR-3.4):** A→B and B→A lock the same two rows in the same ascending order, so the second waits instead of deadlocking ([Database locking](../../brain/resources/database-locking.md)).

Any new money-moving path must follow this table. Code review checks it.

### 3. Steps inside one posting transaction

1. `SET LOCAL lock_timeout = '2s'` and `SET LOCAL statement_timeout = '5s'` (section 4).
2. Take lock 1. A missing account → 404 (there is no row to lock). For deposits and transfers this 404 is decided inside the posting, so it is stored like any other business rejection (step 6, FR-2.10).
3. Take lock 2.
4. **Existing-outcome check, before any business rule** (exactly as [ADR-003](ADR-003-idempotency.md) section 6):
   - Deposits and transfers: `SELECT ... FROM transactions WHERE reference_id = ?`.
     - Existing reference, **same** `request_fingerprint` → store the **200** with the original transaction as the key's `completed` response (owner-guarded, lock 3) and commit, with no new transaction, entries, balance change or chain-head change (FR-2.12). This exit comes **before** the balance check, so a new-key retry of a transfer that succeeded earlier still gets 200 even if the sender has spent the rest of the money since.
     - Existing reference, **different** fingerprint → store the **422** (`reference-id-reused`) the same way and commit (FR-2.12).
     - Only a **new** reference continues to step 5.
   - Reversals: the original is already reversed → 422 (FR-4.4); the original is itself a reversal or a deposit → 422 (FR-4.5).
5. **Business rules, on the locked rows:** for transfers, a funding account as source or destination (FR-1.6) or different currencies (FR-2.6); then the balance: a customer wallet must stay ≥ 0 after the debit (FR-1.11, FR-2.7, FR-4.6).
6. **Business rejection** (the 404 in step 2 or any rule in steps 4 and 5): post nothing, leave balances and the chain head unchanged, store the 4xx (404 or 422) as the key's `completed` response with the owner-guarded update (deposits and transfers, [ADR-003](ADR-003-idempotency.md) step 5), return a rejected result and commit ([ADR-001](ADR-001-technology-stack.md), FR-2.10). A rejected reversal stores nothing and the transfer stays eligible (FR-4.6).
7. **Success:** insert the `transactions` row, insert the two ledger entries with their hashes (ADR-004), update both balances **relative to the stored value** (`UPDATE accounts SET stored_balance = stored_balance + :delta WHERE id = :id`, never a balance computed in the application), advance the chain head, take lock 3 to complete the key (deposits and transfers), commit.
8. **Anything unexpected** throws and rolls back the entries, balances, chain head and stored response together (FR-3.3, [ACID transactions](../../brain/resources/acid-transactions.md)).

### 4. Timeouts and retries

- **Lock timeout 2 s** (`SET LOCAL lock_timeout`): a lock wait longer than this aborts with SQLState `55P03` (`lock_not_available`). It is **not** retried, because waiting that long means heavy contention; the API returns **503** problem details and the client retries later with the same `Idempotency-Key`. Spring's translator (spring-jdbc 7.1.0) has no mapping for `55P03`, so the exception class is not relied on: the retry rule below and the error handler both decide by SQLState.
- **Statement timeout 5 s** (`SET LOCAL statement_timeout`): a safety net so no statement hangs. It aborts with `57014` (`query_canceled`), also mapped to 503 and not retried. It is set per posting transaction only, so reconciliation's longer scans are not affected.
- **Deadlock or serialization failure:** retried by ADR-001's two beans: the outer, non-transactional posting bean's `@Retryable` (`maxRetries = 2`, `delay = 20` ms, `jitter = 10` ms, `multiplier = 2`) calls the inner `@Transactional` posting method once per attempt, so each attempt is a fresh transaction, then 503. **The retry is chosen by SQLState only:** the `predicate` retries only when an `SQLException` in the cause chain has SQLState `40P01` or `40001`, and no `includes` or `excludes` are set, because Spring applies those type filters before the predicate. Spring maps `40001` to `CannotAcquireLockException`, so a class filter cannot separate "retry" from "don't retry", and nothing else is retried: not `55P03`, `57014` or `ClaimLostException` (agreed in PR #44, [posting-service interface §4](../design/posting-service-interface.md)). With the lock order above, deadlocks should not occur and Read Committed raises no serialization failures; the retry is the safety net FR-3.4 asks for.
- **Connection pool:** HikariCP waits at most 5 s each time a request asks for a free connection (already set by the skeleton), then 503.
- **No request-level time bound is claimed.** `lock_timeout` limits **each lock wait** and `statement_timeout` **each statement**; neither limits a transaction or a request ([PostgreSQL 18: client connection defaults](https://www.postgresql.org/docs/18/runtime-config-client.html)). One attempt can wait on up to four locks (two account rows, the chain head, the key row) and run several statements; a retry asks the pool for a connection again; application and network time come on top. So these settings do not prove that a posting finishes inside ADR-003's 30-second lease. A rough figure of about 13 s for three slow attempts is an **unverified estimate**; real posting times are measured in the load test (TBD-12).
- **Correctness does not depend on the lease** (ADR-003): if a slow but healthy posting outlives its lease and another request with the same key and payload takes the key over, the owner-token guard lets only one of them commit. The slow posting's final guarded update matches 0 rows, so it rolls back everything, including its entries and chain-head change. The lease length only decides how often a slow request is taken over and rolled back; whether 30 s is long enough stays an open question for measurement.

### 5. Database constraints (NFR-5)

- `CHECK (account_type = 'funding' OR stored_balance >= 0)` on `accounts`: even a bug cannot leave a customer wallet negative (FR-1.11). A violation is a bug and returns 500, never a normal rejection.
- `CHECK (amount > 0)` on `ledger_entries`; `UNIQUE` on `transactions.reference_id` and on `transactions.original_transfer_id`; foreign keys from entries to transactions and accounts.
- The posting role has no `UPDATE`, `DELETE` or `TRUNCATE` on ledger entries or transactions; it may update only `accounts.stored_balance`, `chain_head` and idempotency rows (ADR-001, ADR-004).

### 6. Reads

Wallet details, balances and entry lists are plain reads at Read Committed with no locks: they see the latest committed state and never block postings.

## Consequences

- Same-wallet postings queue on the account row; different-wallet postings take their account locks in parallel but then queue on the global chain head until commit (ADR-004). Every deposit in one currency also queues on that currency's funding account. At the SRS's proposed load (NFR-1: 10 concurrent clients; NFR-2: 100 concurrent transfers on one wallet) each posting holds the head for a few milliseconds; the load test (TBD-12) measures it.
- One rule for every path: any code that moves money must follow section 2, or it can deadlock or bypass the balance check.
- Business rejections commit (to store the response); only unexpected errors roll back.
- The lock timeout can turn extreme contention into 503s instead of long waits; the client retries with the same key, and idempotency keeps that safe.

**Confirmation (tests; each simulated client has its own connection, all start together on a `CyclicBarrier`, every wait has a timeout; [Concurrency testing](../../brain/resources/concurrency-testing.md)):**

- The three FR-3 acceptance examples (2 × INR 80, 2 × INR 30, 10 × INR 30), repeated many times: exact final balances, exactly one debit/credit pair per success, none for rejections, reconciliation `ok`.
- Opposite directions: many A→B and B→A transfers at once with enough funds → all succeed, no `40P01` reaches a client, exact balances (FR-3.4).
- Mixed: concurrent deposits, transfers and a reversal on one wallet → final balances equal some sequential order; reconciliation passes; the chain has no gap or fork (FR-3.1, FR-3.5).
- Two concurrent reversals of one transfer → one 201, one 422, exactly one reversal posted (FR-4.4).
- Waiting really happens: hold an account lock in one connection and confirm the other is blocked on it with `pg_blocking_pids` before releasing ([Isolation levels](../../brain/resources/isolation-levels.md)).
- Negative control: a test-only version that reads with a plain `SELECT` and writes a computed balance, with both reads forced before either write, must show a lost update; this proves the tests can catch the race ([Database locking](../../brain/resources/database-locking.md)).
- Rollback (TQ-2): inject a failure after the first entry and balance update → no entries, no balance change, chain head unchanged, no stored success response (FR-3.3).
- Lock timeout: hold a wallet lock for longer than 2 s → the waiting request gets 503 problem details after exactly **one** posting attempt (`55P03` is not retried), and **nothing is committed**: no `transactions` row, no entries, both balances and the chain head unchanged.
- Deadlock retry: inject one `40P01` → the transfer posts exactly once.
- Wrapped serialization failure: inject one `40001` `SQLException` wrapped in another exception type (for example a `RuntimeException` whose cause is the `SQLException`) → the predicate retries it, the second attempt commits, and the transfer posts exactly once.
- Constraint: a direct `UPDATE` that would make a customer wallet negative fails on the `CHECK`.
- Load (NFR-2): 100 concurrent transfers on one wallet → correct balance and no lost updates.
- Reference replay before the balance check (FR-2.12): transfer INR 80 from a wallet holding INR 100 with key K1 and `reference_id` R; spend the remaining INR 20; retry with a **new** key K2 and the same R and payload → 200 with the original transfer, no new entries, balances and chain head unchanged, K2 stored as `completed` 200. The same with a different amount → 422 `reference-id-reused`.
- Slow posting and lease expiry: hold a posting inside its transaction (test hook) past the 30-second lease; a retry with the same key and payload takes the key over and posts; release the slow posting → its guarded update matches 0 rows and it rolls back; exactly one posting exists, the chain has no gap or fork, and neither request gets a 5xx (the slow one answers 409 or the replay, as ADR-003 section 4 describes).

**Revisit when:** a feature adds a rule across several accounts (holds or limits; write skew becomes possible), the chain head or a funding account becomes the bottleneck in the load test, or the 2-second lock timeout causes 503s, or postings outlive the 30-second lease, under the SRS's proposed load.

## Open questions for the team

1. Lease length against real posting times: the 2 s lock timeout and 5 s statement timeout apply per wait and per statement, so they do not bound a request. Measure posting latency in the load test (TBD-12) and confirm the 30-second lease with coDEmaVEriCK06; correctness does not depend on it.
2. A transfer from a wallet to itself is not covered by the SRS. The locking handles it (one row), but whether it is allowed is a business rule the team must decide without contradicting the SRS.

## References

- [Database locking](../../brain/resources/database-locking.md)
- [Isolation levels](../../brain/resources/isolation-levels.md)
- [ACID transactions](../../brain/resources/acid-transactions.md)
- [Concurrency testing](../../brain/resources/concurrency-testing.md)
- [Immutable ledger and reversals](../../brain/resources/immutable-ledger-reversals.md)
- [Reconciliation](../../brain/resources/reconciliation.md)
- [ADR-001: Technology stack](ADR-001-technology-stack.md)
- [ADR-003: Idempotency keys and reference IDs](ADR-003-idempotency.md)
- [ADR-004: Tamper evidence](ADR-004-tamper-evidence.md)
- [Stage 2 design](../design.md)
- [Final SRS v1.0](../SRS_Final.pdf) (entry point: [docs/srs.md](../srs.md)): FR-1.6, FR-1.9 to FR-1.11, FR-2.6, FR-2.7, FR-2.10, FR-2.12, FR-3.1 to FR-3.5, FR-4.4 to FR-4.6, FR-5.6, NFR-1, NFR-2, NFR-5, TQ-2, TQ-4, TBD-9, TBD-12
