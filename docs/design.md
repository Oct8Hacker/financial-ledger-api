# Stage 2 design

Status: Draft for team review. Owner: OmAghera (P4). Requirements: SE-2, SE-3, SB-3, FR-1 to FR-5.

## Source baseline

Inputs are SRS v1.0 and the supplied P2/P3/P4 handoffs. The reviewed local srs.tex in the user's SE project directory has SHA-256 d32329c170568c1f12e6b57eee327c2b1b05d021a42ddd571ae166e6911b89ba. It includes the user's approved editing requests in this chat. Uploading that matching SRS baseline remains a team action because it is absent from main.

Main baseline: f584398. ADR-001 is Proposed in PR #31. PR #32 proposes the application skeleton. Downloaded P2/P4 drafts are inputs pending owner review.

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
    LEDGER_ENTRY ||--o{ CHECKPOINT : anchors
    ACCOUNT {
        uuid id PK
        string currency
        bigint stored_balance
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
        uuid original_transfer_id FK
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
    }
    IDEMPOTENCY_RECORD {
        bytes key_hash PK
        bytes fingerprint
        string status
        uuid owner_token
        string stored_response
    }
    CHECKPOINT {
        bigint chain_seq
        uuid entry_id
        bytes entry_hash
        timestamp recorded_at
    }
~~~

An account specializes as exactly one wallet or funding account. Each wallet has one owner and a unique owner/currency pair. Each funding currency is unique. Stored balances use credits minus debits per the corrected SRS. Customer balances are nonnegative. Each v1 money movement has exactly two entries. Deposits/transfers carry permanently unique reference_id values. One reversal references one original transfer.

The optional transaction association on an idempotency record represents successful outcomes and reference replays. Rejections and in-progress claims have no resulting transaction. Checkpoints have logical references only because they live outside PostgreSQL. Genesis has no entry. Schema details need P1 review.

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
    P->>D: Begin posting transaction
    P->>D: Lock affected accounts in UUID order
    P->>D: Check balance and reference uniqueness
    P->>D: Lock chain head
    P->>D: Append entries and update balances and head
    P->>D: Guarded key completion with owner token
    alt Ownership retained
        P->>D: Commit
        P-->>C: Created response
    else Ownership lost or posting fails
        P->>D: Rollback
        P-->>I: Resolve retry or stored outcome
    end
~~~

An observed in_progress key yields 409 before payload comparison. Completed keys replay the same fingerprint's result and reject changed payloads with 422. New keys reusing a reference follow the SRS 200/422 outcomes. P2 supplies final takeover, reference-race and error sequences. P1 supplies reversal and deadlock-retry sequences.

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
| ADR-001 stack | [PR #31](https://github.com/Oct8Hacker/financial-ledger-api/pull/31) | Team accepts, then cite merged ADR |
| ADR-002 concurrency | Planned docs/adr/ADR-002-concurrency.md | P1 supplies ADR, ER review and sequences |
| ADR-003 idempotency | Supplied P2 draft, planned docs/adr/ADR-003-idempotency.md | P2 opens PR and confirms locks/lease |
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
