# Stage 2 design

Status: Draft for team review. Owner: OmAghera (P4). Requirements: SE-2, SE-3, SB-3, FR-1 to FR-5.

## Source baseline

The requirements baseline is [SRS v1.0](srs.md), merged in [PR #35](https://github.com/Oct8Hacker/financial-ledger-api/pull/35). The PDF is authoritative; this draft does not change its requirements.

ADR-001 to ADR-004 were accepted together in PR #41. The application skeleton was merged in PR #32. Idempotency flow and fields follow [ADR-003](adr/ADR-003-idempotency.md).

## Architecture and components

A single Java/Spring Boot service and PostgreSQL follow the accepted ADR-001. The components below are planned responsibilities, not implemented classes. Atomic posting and locking follow the ACID and database-locking notes under References.

~~~mermaid
flowchart LR
    client["API client and skills"] --> api["HTTP validation and admin authorization"]
    api -->|Deposit or transfer| idem["Idempotency coordination"]
    idem --> posting["Deposit, transfer and reversal service"]
    api -->|Admin reversal| posting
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

This combines SRS logical entities and ADR-004 metadata. The [W1 migration](../src/main/resources/db/migration/V2__ledger_schema.sql) defines the physical tables and constraints.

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
        bytes prev_hash UK
        bytes entry_hash
        int format_version
        int key_id
        timestamp created_at
    }
    CHAIN_HEAD {
        smallint id PK
        bigint last_seq
        bytes last_hash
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

An account specializes as exactly one wallet or funding account. Each wallet has one owner and a unique owner/currency pair. Each funding currency is unique. Stored balances use credits minus debits per the corrected SRS. Customer balances are nonnegative. The unique pair (transaction_id, direction) permits at most one debit and one credit. W3 and W5 write both entries for the same amount and currency in one transaction. W6 verifies the pair during reconciliation. Deposits/transfers carry permanently unique reference_id values. A nullable UNIQUE foreign key original_transfer_id enforces at most one reversal per original transfer (LD-4); eligibility checks require the original to be a transfer, not a reversal.

Currency and account_type are immutable ACCOUNT fields fixed at creation, read through account_id when hashing and verifying an entry (LD-2, LD-5). ACCOUNT.created_at supplies the wallet creation time; USER, TRANSACTION and LEDGER_ENTRY each persist their own created_at. The application sets ledger timestamps and truncates to microseconds before persistence and hashing, rather than using DEFAULT now().

IDEMPOTENCY_RECORD maps to ADR-003's idempotency_keys. The response fields retain the status, exact body and optional Location header; completed_at is null until completion. request_fingerprint supports permanent reference comparison. The optional transaction association on an idempotency record represents successful outcomes and reference replays only, not a database foreign key in either direction. Rejections and in-progress claims have no resulting transaction. Checkpoints have logical references only because they live outside PostgreSQL. CHAIN_HEAD holds the current tip in one row (id = 1). At genesis, last_seq is zero and last_hash is 32 zero bytes. The tip has no foreign key to an entry.

## Posting sequence for P1/P2 review

This sequence follows the [agreed posting-service interface](design/posting-service-interface.md) for a validated deposit or transfer whose caller acquired the claim. The known-rollback branch can occur at any database step with a confirmed rollback. A successful retry follows the guarded-completion path.

~~~mermaid
sequenceDiagram
    participant C as Client
    participant H as HTTP layer (W7)
    participant I as Idempotency service (W4)
    participant P as Posting service (W3)
    participant D as Database
    C->>H: Request and key
    H->>I: Validated request and key
    I->>D: Claim key in short transaction
    D-->>I: Claim committed
    I->>P: Execute as claim owner
    alt Posting reaches guarded completion
        P->>D: Begin posting transaction at Read Committed
        P->>D: Lock affected accounts in UUID order
        alt Missing account
            P->>P: Prepare 404
        else Accounts found
            P->>D: Lock chain head and look up reference
            alt Same reference and fingerprint
                P->>P: Prepare 200 from original transaction
            else Reference conflict or failed business rule
                P->>P: Prepare 422
            else New valid posting
                P->>D: Insert transaction
                P->>D: Append debit using locked head
                P->>D: Append credit using debit hash
                P->>D: Update balances
                P->>D: Advance head to credit
                P->>P: Prepare 201
            end
        end
        P->>H: Render PostingOutcome inside transaction
        H-->>P: StoredResponse
        P->>D: Complete key under owner-token guard
        alt Guard updates zero rows
            P->>D: Roll back whole transaction
            P-->>I: ClaimLostException (no posting retry)
            I->>D: Re-read key for 409, replay or re-claim
        else Guard succeeds
            P->>D: COMMIT
            alt Commit confirmed
                P-->>H: Return original StoredResponse
                H-->>C: Send stored status, body bytes and Location if present
            else Connection lost during commit
                P-->>H: Unknown commit outcome, retain claim
                H-->>C: Return 503
            end
        end
    else Database failure with known rollback
        P->>D: Roll back failed attempt
        Note over P,D: Retry only 40P01 or 40001, same claim, at most 3 attempts
        P-->>I: Terminal server error
        I->>D: Release claim once under owner-token guard
        I-->>H: Server error
        H-->>C: Return 503 for timeout or retry exhaustion, 500 for unexpected reference_id uniqueness violation
    end
~~~

The claim service returns Claimed, Replay, InProgress (409), PayloadMismatch (422), or Unavailable (503). It handles takeover and re-claims a vanished row internally, with at most three claim attempts. An in_progress key with a live lease yields 409 for any payload. An expired lease with the same fingerprint permits atomic owner-token takeover in a short transaction; a changed fingerprint still gets 409. If takeover loses a race, re-read the key. Completed keys replay the same fingerprint's result and reject changed payloads with 422. These are ADR-003's stuck-key recovery rules (accepted in PR #41), not changes to the SRS.

The final owner-token guard applies to all outcomes, including business rejections and reference replays. A zero-row update rolls back everything and re-reads the key, yielding 409 while the new owner is running or its completed result. If the key row is gone on any re-read, return to the claim step, with at most 3 claim attempts per request; if it is still missing after the third attempt, return 503, not 409 (ADR-003 section 4). Business rejection commits a completed 404 or 422 without a transaction row, entries, balance changes or head advancement (FR-2.10). After a known rollback, W3 retries only SQLStates 40P01 and 40001 with the same claim, for at most three attempts total. On a terminal server error after a known rollback, W4 releases the claim once under the owner-token guard. An unknown commit outcome returns 503 and keeps the claim. A same-key retry replays the stored response if the commit succeeded. Otherwise it returns 409 while the lease is live and can take over once the lease expires. Existing reference comparison precedes new-posting balance checks, so a valid reference replay cannot become an insufficient-funds rejection. All transaction inserts occur after the head lock to avoid a unique-reference-index/head lock cycle.

This sequence describes keyed deposits and transfers. Reversals use the same account/head lock order and atomic ledger writes without an idempotency-key claim; the admin endpoint calls reverse() directly. A missing original returns 404 before wallet locking. Once the accounts and head are locked, W3 checks reversal eligibility before writing. The load test will measure posting times against the lease (TBD-12).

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
| ADR-001 stack | [ADR-001](adr/ADR-001-technology-stack.md) (Accepted, PR #41) | — |
| ADR-002 concurrency | [ADR-002](adr/ADR-002-concurrency.md) (Accepted, PR #41) | Lease length measured in the load test (TBD-12) |
| ADR-003 idempotency | [ADR-003](adr/ADR-003-idempotency.md) (Accepted, PR #41) | Lease length measured in the load test (TBD-12) |
| ADR-004 tamper evidence | [ADR-004](adr/ADR-004-tamper-evidence.md) (Accepted, PR #41) | Checkpoint interval revisited after the load test |

Planned paths are plain text until their files exist. Stage 2 completion needs owner-reviewed diagrams, ADR decisions and local-check with evaluations. Write stage-2-review at that checkpoint.

TBD-7 remains with the TA. Suggested question for the existing course channel: "Our SRS rejects cross-currency transfers and supports INR-to-INR and USD-to-USD. Does the course require conversion, or is this scope acceptable?" No TA contact or response was supplied.

The stack research cited by ADR-001 is filed under [brain resources](../brain/resources/spring-boot-for-the-ledger.md).

## References

- [ACID transactions](../brain/resources/acid-transactions.md)
- [Database locking](../brain/resources/database-locking.md)
- [Immutable ledger and reversals](../brain/resources/immutable-ledger-reversals.md)
- [Idempotency keys](../brain/resources/idempotency-keys.md)
- [Reconciliation](../brain/resources/reconciliation.md)
- [Ledger hash chain](../brain/resources/ledger-hash-chain.md)

- [ADR-003: Idempotency keys and reference IDs](adr/ADR-003-idempotency.md)
- [ADR-004: Tamper evidence](adr/ADR-004-tamper-evidence.md)
