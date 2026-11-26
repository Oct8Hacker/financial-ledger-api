# Stage 2 design

Status: Draft for team review. Owner: OmAghera (P4). Requirements: SE-2, SE-3, SB-3, FR-1 to FR-5.

## Source baseline

The requirements baseline is [SRS v1.0](srs.md), merged in [PR #35](https://github.com/Oct8Hacker/financial-ledger-api/pull/35). The PDF is authoritative; this draft does not change its requirements.

ADR-001 is Proposed in [PR #31](https://github.com/Oct8Hacker/financial-ledger-api/pull/31). PR #32 proposes the application skeleton. Idempotency flow and fields follow the Proposed [ADR-003](adr/ADR-003-idempotency.md), merged through PR #34, subject to P1/P2 review. ADR-004 remains Proposed.

## Architecture and components

**ASSUMPTION:** A single Java/Spring Boot service and PostgreSQL follow proposed ADR-001. These are proposed responsibilities, not implemented classes. Atomic posting and locking follow the ACID and database-locking notes under References.

~~~mermaid
flowchart LR
    client["API client and skills"] --> api["HTTP validation and admin authorization"]
    api --> idem["Idempotency coordination"]
    idem --> posting["Deposit, transfer and reversal service"]
    posting --> append["Ledger append and HMAC"]
    posting --> db[("PostgreSQL")]
    append --> db
    api --> scan["Read-only reconciliation"]
    scan --> db
    scan --> anchors["Independent checkpoint files"]
    writer["Operator checkpoint writer"] --> db
    writer --> anchors
    secrets["Environment secrets"] --> append
    secrets --> api
~~~

Database and checkpoint access sit behind provider interfaces (SE-6). The writer reads committed tips. The API reads anchors. Posting updates balances, entries, head and result atomically. Reconciliation checks currency totals, wallet balances, individual transactions and the chain.

## Logical ER model

This combines SRS logical entities and ADR-004 metadata. P1 must review the physical schema and constraints.

~~~mermaid
erDiagram
    USER ||--o{ WALLET : owns
    ACCOUNT ||--o| WALLET : specializes
    ACCOUNT ||--o| FUNDING_ACCOUNT : specializes
    ACCOUNT ||--o{ LEDGER_ENTRY : receives
    TRANSACTION ||--|{ LEDGER_ENTRY : contains
    TRANSACTION o|--o| TRANSACTION : reverses
    TRANSACTION o|--o{ IDEMPOTENCY_RECORD : returned_by
    LEDGER_ENTRY |o--o{ CHECKPOINT : anchors
    USER {
        uuid id PK
        timestamp created_at
    }
    ACCOUNT {
        uuid id PK
        string currency
        bigint stored_balance
        string account_type
        timestamp created_at
    }
    WALLET {
        uuid account_id PK
        uuid user_id FK
    }
    FUNDING_ACCOUNT {
        uuid account_id PK
    }
    TRANSACTION {
        uuid id PK
        string type
        string currency
        string reference_id UK
        uuid original_transfer_id FK, UK
        bytes request_fingerprint
        timestamp created_at
    }
    LEDGER_ENTRY {
        uuid id PK
        uuid account_id FK
        uuid transaction_id FK
        bigint chain_seq UK
        string direction
        bigint amount
        bytes prev_hash
        bytes entry_hash
        int format_version
        int key_id
        timestamp created_at
    }
    IDEMPOTENCY_RECORD {
        bytes key_hash PK
        bytes fingerprint
        string status
        uuid owner_token
        timestamp locked_until
        int response_status
        string response_body
        string response_location
        timestamp created_at
        timestamp completed_at
    }
    CHECKPOINT {
        bigint chain_seq
        uuid entry_id
        bytes entry_hash
        timestamp recorded_at
    }
~~~

An account specializes as exactly one wallet or funding account. Each wallet has one owner and a unique owner/currency pair. Each funding currency is unique. Stored balances use credits minus debits per the corrected SRS. Customer balances are nonnegative. Each v1 money movement has exactly two entries. Deposits/transfers carry permanently unique reference_id values. A nullable UNIQUE foreign key original_transfer_id enforces at most one reversal per original transfer (LD-4); eligibility checks require the original to be a transfer, not a reversal.

Currency and account_type are immutable ACCOUNT fields fixed at creation, read through account_id when hashing and verifying an entry (LD-2, LD-5). ACCOUNT.created_at supplies the wallet creation time; USER, TRANSACTION and LEDGER_ENTRY each persist their own created_at. The application sets ledger timestamps and truncates to microseconds before persistence and hashing, rather than using DEFAULT now().

IDEMPOTENCY_RECORD maps to ADR-003's idempotency_keys. The response fields retain the status, exact body and optional Location header; completed_at is null until completion. request_fingerprint supports permanent reference comparison. The optional transaction association on an idempotency record represents successful outcomes and reference replays only, not a database foreign key in either direction. Rejections and in-progress claims have no resulting transaction. Checkpoints have logical references only because they live outside PostgreSQL. Genesis has no entry. Schema details need P1 review.

## Posting sequence for P1/P2 review

**ASSUMPTION:** This combines P2's claim-first proposal with ADR-004's proposed lock order. Validation includes the SRS balance and reversal eligibility checks.

~~~mermaid
sequenceDiagram
    participant C as Client
    participant I as Idempotency service
    participant P as Posting service
    participant D as Database
    C->>I: Validated request and key
    I->>D: Claim key in short transaction
    D-->>I: Claim committed
    I->>P: Execute as claim owner
    P->>D: Begin posting transaction at Read Committed
    P->>D: Lock affected accounts in UUID order
    P->>D: Lock chain head
    P->>D: Check reference and business rules
    alt New valid posting
        P->>D: Insert transaction, append entries, update balances and head
        P->>P: Prepare 201 response
    else Existing reference with same fingerprint
        P->>P: Prepare 200 with original transaction, no posting
    else Business rejection
        P->>P: Prepare 422, no entries or balance changes, head unchanged
    end
    P->>D: Store response and completed status guarded by owner token
    alt Ownership retained and no database failure
        P->>D: Commit posting or completed rejection or reference replay
        P-->>C: Return committed 201, 200 or 422
    else Ownership lost or database failure
        P->>D: Rollback whole transaction
        P-->>I: Re-read key on lost ownership, otherwise resolve failure
    end
~~~

An in_progress key with a live lease yields 409 for any payload. An expired lease with the same fingerprint permits atomic owner-token takeover in a short transaction; a changed fingerprint still gets 409. If takeover loses a race, re-read the key. Completed keys replay the same fingerprint's result and reject changed payloads with 422. These are ADR-003's proposed stuck-key recovery rules, not changes to the SRS.

The final owner-token guard applies to all outcomes, including business rejections and reference replays. A zero-row update rolls back everything and re-reads the key, yielding 409 while the new owner is running or its completed result. If the key row is gone on any re-read, return to the claim step, with at most 3 claim attempts per request; if it is still missing after the third attempt, return 503, not 409 (ADR-003 section 4). Business rejection commits a completed 422 without a transaction row, entries, balance changes or head advancement (FR-2.10). A database failure rolls back; only a known rollback permits guarded claim release. An unknown commit outcome leaves the claim intact for replay/recovery. Existing reference comparison precedes new-posting balance checks, so a valid reference replay cannot become an insufficient-funds rejection. All transaction inserts occur after the head lock to avoid a unique-reference-index/head lock cycle.

This sequence describes keyed deposits and transfers. Reversals use the same account/head lock order and atomic ledger writes without an idempotency-key claim; P1 supplies the reversal eligibility and retry sequence. P1/P2 must confirm timeout and lease bounds.

## Reconciliation sequence owned by P4

~~~mermaid
sequenceDiagram
    participant A as Administrator
    participant R as Reconciliation
    participant F as Checkpoint store
    participant D as Database
    A->>R: GET reconciliation with admin key
    R->>F: Capture immutable checkpoint set
    F-->>R: Retained anchors
    R->>D: Begin read-only Repeatable Read
    R->>D: Read totals, wallets, transactions, entries and head
    D-->>R: One consistent snapshot
    R->>R: Evaluate four checks and captured anchors
    R->>D: End read transaction
    R-->>A: 200 ok or mismatch with evidence
~~~

Authorization failure returns 401. Unavailable checkpoint storage or database access returns a 5xx problem. A separate writer publishes committed tips. See [ADR-004](adr/ADR-004-tamper-evidence.md) for detection limits and error details.

## ADR register and outstanding handoffs

| Decision | Current reference | Follow-up |
|---|---|---|
| ADR-001 stack | [ADR-001](adr/ADR-001-technology-stack.md) (merged in PR #31) | Team acceptance |
| ADR-002 concurrency | [ADR-002](adr/ADR-002-concurrency.md) (Proposed) | Team review; endorses the shared lock order and the 30 s lease |
| ADR-003 idempotency | [ADR-003](adr/ADR-003-idempotency.md) (merged in PR #34) | P1/P2 confirm locks, lease and final acceptance |
| ADR-004 tamper evidence | [Proposal](adr/ADR-004-tamper-evidence.md) | Team reviews checkpoint and concurrency decisions |

Planned paths are plain text until their files exist. Stage 2 completion needs owner-reviewed diagrams, ADR decisions and local-check with evaluations. Write stage-2-review at that checkpoint.

TBD-7 remains with the TA. Suggested question for the existing course channel: "Our SRS rejects cross-currency transfers and supports INR-to-INR and USD-to-USD. Does the course require conversion, or is this scope acceptable?" No TA contact or response was supplied.

After PR #31 merges, run brain-refine on spring-boot-for-the-ledger, move it to resources and fix ADR-001 citations. That note is absent from this main baseline, so this move remains pending.

## References

- [ACID transactions](../brain/resources/acid-transactions.md)
- [Database locking](../brain/resources/database-locking.md)
- [Immutable ledger and reversals](../brain/resources/immutable-ledger-reversals.md)
- [Idempotency keys](../brain/resources/idempotency-keys.md)
- [Reconciliation](../brain/resources/reconciliation.md)
- [Ledger hash chain](../brain/resources/ledger-hash-chain.md)

- [ADR-003: Idempotency keys and reference IDs](adr/ADR-003-idempotency.md)
- [ADR-004: Tamper evidence](adr/ADR-004-tamper-evidence.md)
