# ADR-004: Tamper evidence with an HMAC hash chain

## Status

Proposed

- Date: 2026-11-25
- Owner: OmAghera (P4)
- Requirements: FR-3.5, FR-4.1, FR-4.8, FR-5.5 to FR-5.10, LD-5, LD-7, NFR-3, NFR-8, TQ-1, TBD-11
- Prepared using the repository ADR template and brain-query Mode B.
- Dependencies awaiting review: [ADR-001, PR #31](https://github.com/Oct8Hacker/financial-ledger-api/pull/31), ADR-002 concurrency and ADR-003 idempotency.
- SRS source record: [P4 design document](../design.md#source-baseline).

## Context

SRS v1.0 requires keyed hashes of ledger-entry contents and the preceding hash, a linear chain under concurrent posting, and verification in reconciliation. It requires independent checkpoints and reporting the first detected break. It documents an unanchored tail and compromised keys as detection limits. Reconciliation is read-only and compares all database data in one snapshot. A completed scan returns 200 with ok or mismatch. An incomplete scan returns a 5xx error.

The four brain notes under References support HMAC chaining, independent anchors, deterministic serialization, append-only database privileges and atomic chain-head updates.

**ASSUMPTION:** ADR-001's proposed Java/PostgreSQL stack will be accepted. Its acceptance and matching ADR-002/003 lock rules are prerequisites to implementing this proposal.

**Decision drivers:** deterministic verification, linear concurrent inserts, rollback safety, useful failure evidence, independent anchors and measured scanning cost.

**Considered options:** A plain hash chain cannot meet the keyed-hash requirement. A global HMAC chain gives one insertion order. Per-account chains need cross-chain coordination and a different verification contract. A sequence number alone does not serialize reads and updates of the previous hash. Restricted fixed fields provide a simple canonical format. Key rotation and forward-secure key evolution remain outside v1.

## Decision

### Hash and canonical representation

Use HMAC-SHA256 with a full 32-byte output.

    entry_hash = HMAC-SHA256(K, prev_hash_bytes || UTF8(canonical_entry))
    canonical_entry = v1|1|chain_seq|entry_id|transaction_id|account_type|account_id|direction|amount|currency|created_at

**ASSUMPTION:** This exact format is the proposed resolution of the serialization question in the hash-chain note.

The second field is the key ID, fixed at 1. Version and key ID are persisted and authenticated. Unknown versions or key IDs are invalid entry metadata and fail the chain check.

- Positive integers use ASCII digits without a sign, whitespace or leading zero. Amounts are exact minor units.
- UUIDs use lowercase canonical form. Account type is wallet or funding, direction is D or C, and currency is INR or USD.
- Timestamps use UTC, exactly six fractional digits and a final Z. Normalize to persisted precision before hashing.
- Hashes are binary 32-byte values. The first predecessor is 32 zero bytes.
- No newline, BOM or trailing separator is present. No field accepts the delimiter.
- SRS ledger-entry contents are covered. Transaction metadata such as reference_id and reversal linkage retain separate integrity constraints.

Schema decisions add unique positive chain_seq, non-null fields, supported version/key constraints and 32-byte hash constraints.

### Atomic append and lock agreement

Initialize one chain_head row with last_seq = 0 and last_hash = 32 zero bytes. Every successful deposit, transfer and reversal locks the head, allocates consecutive numbers from last_seq, hashes and inserts the debit followed by the credit, then advances the head. Commit entries, balances, transaction metadata and any completed idempotency response together. Rollback also restores allocated sequence numbers and the head, leaving no gap.

**ASSUMPTION:** Proposed shared order for ADR-002/003 is affected account rows in ascending UUID order, then the chain head, then the final guarded idempotency update where applicable. Include funding accounts on deposits. Separate claim/takeover transactions touch only their key row and commit before acquiring account locks. Reversals enforce one reversal per original atomically.

The supplied P2 draft uses a final owner_token-guarded update. If it affects zero rows, roll back the entire posting, including the head. The 30-second lease remains P2's proposal for review against P1's timeout/retry bounds. Lease expiry alone cannot authorize two commits.

P1 must review original-transfer locks, uniqueness checks and implicit foreign-key locks before endorsing a universal order. Integration tests must exercise these paths and retry recovery. This order is a coordination proposal, not recorded team agreement.

Only chain_head is mutable by the posting role. Ledger entries lack UPDATE, DELETE and TRUNCATE privileges, including through inherited roles. Verification recomputes the chain and checks the cached head.

### Key lifecycle

Read LEDGER_HMAC_KEY as strict base64 requiring at least 32 decoded random bytes. Fail startup on missing or invalid material. Keep it separate from the admin key. Never store it in the ledger, return it or log it. Compare MAC bytes in constant time.

Retain the same protected key for the lifetime of persisted v1 data. A fresh test database can use a fresh key. Restarting against existing data must reuse its key. A wrong valid-length key causes verification failure. Losing the key requires operator recovery from its protected backup.

### Independent checkpoints

**ASSUMPTION:** Choose an operator-managed append-only checkpoint directory outside the database, with a separate writer identity. The API and database service identities cannot write or remove checkpoints. The API can read them. Logs and same-database rows may hold diagnostic copies. Verification uses the independently retained files.

The writer reads the latest committed ledger tip on the primary in one read-only transaction and records chain_seq, entry_id, entry_hash and recorded_at. Publish each immutable complete record atomically and preserve earlier records. The writer has read-only ledger access and exclusive checkpoint publication access. Its host administrator remains inside the trust boundary.

Initialize a retained genesis checkpoint with sequence zero, null entry ID and zero hash. Attempt a checkpoint every five minutes and on operator request, after a tip has committed. Skip duplicate tips. Failed publication alerts the operator and retains the previous checkpoint. Five minutes is a scheduling target. Downtime can leave a longer unanchored interval. Report the latest successful checkpoint time.

Freeze the list and contents of published checkpoints before starting the reconciliation database snapshot. They describe already committed entries on the same primary and should be visible to the later snapshot. Ignore publications after this capture until the next scan. Validate complete records and monotonic sequence order. Missing, unreadable or malformed storage makes the scan incomplete (503).

Reconciliation never publishes checkpoints or writes database state. Deployment permissions and atomic publication must be demonstrated before accepting this storage choice.

### Verification and response

Within one read-only Repeatable Read transaction, read balances, entries, transaction totals and chain_head. Stream entries ordered by chain_seq.

1. Require sequences 1, 2, 3 and so on. At a gap, identify the next surviving entry and missing sequence range.
2. Compare stored prev_hash to the preceding stored hash, then recompute and compare the current hash.
3. Compare each captured checkpoint with its entry ID and recomputed hash.
4. Compare chain_head with the final entry. An empty ledger requires the genesis head and no non-genesis checkpoints.

For a deleted checkpointed suffix or entirely deleted ledger, the checkpoint supplies the missing entry ID and sequence. For an unanchored head mismatch with no surviving row, entry_id may be null and the response identifies the expected sequence and observed head.

Report the earliest detectable break by sequence. Changed contents fail at that row. A middle deletion is first detected at the next surviving row. Anchor failures can identify a missing checkpointed row. Keep one first-break diagnostic for the chain check, with failure count 1. This counts a failed chain check, not the unknown number of tampered rows. Other checks retain their SRS counts and 100-detail limits.

A completed check failure yields 200/mismatch. Operational failure that prevents completion yields a 5xx problem response.

To exercise the SRS unanchored-tail limit, delete the tail AND rewind the mutable head to the retained prefix. Leaving the head at a deleted suffix instead produces head_mismatch. Independent checkpoints still constrain earlier history. Key compromise removes assurance from MACs alone. Authorization and semantic transaction correctness require their own controls.

## Consequences

An ordinary two-entry money movement needs two HMAC calculations, one per entry. The global head serializes the append portion. Reconciliation scans entries and captured checkpoints. NFR-3's five-second target must be measured on 100,000 entries including I/O and serialization. No benchmark has been run.

The checkpoint writer adds deployment permissions, retention and recovery work. Storage failure is visible to reconciliation. A host takeover able to alter keys and independent anchors is outside this protection boundary.

**Confirmation:** Planned application tests, not executed by this documentation PR.

- Golden canonical bytes and HMAC vectors, timestamp persistence round-trip, and each field changed separately.
- Old-row update, middle-row deletion, checkpointed-suffix deletion and complete ledger deletion. Assert first-break evidence.
- Empty genesis chain passes. Inaccessible or malformed checkpoint storage yields 503.
- Unanchored-tail deletion with and without rewinding the head exercises undetectable truncation and head_mismatch respectively.
- Concurrent deposits/transfers/reversals produce unique gap-free sequences. Failure before commit restores entries, balances and head.
- Stale idempotency ownership makes final completion fail and rolls back the posting and head.
- A checkpoint published during a scan causes no false mismatch. All database checks use one snapshot.
- Validate keys, privileges, protected checkpoint permissions and secret-free logs.
- Measure NFR-3 and report environment and elapsed time.

**Revisit when:** measured head contention limits throughput, key rotation becomes required, or checkpoint deployment changes.

### Human review items

P1/P2 must confirm locks and failure/retry interaction. The team must accept checkpoint permissions and scheduling. This ADR stays Proposed until review.

## References

- [Ledger hash chain](../../brain/resources/ledger-hash-chain.md)
- [Immutable ledger and reversals](../../brain/resources/immutable-ledger-reversals.md)
- [Reconciliation](../../brain/resources/reconciliation.md)
- [Database locking](../../brain/resources/database-locking.md)
- [ADR-001 proposal, PR #31](https://github.com/Oct8Hacker/financial-ledger-api/pull/31)
- SRS v1.0 and P2/P4 drafts identified in the design source baseline.
