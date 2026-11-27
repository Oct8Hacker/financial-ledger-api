# ADR-004: Tamper evidence with an HMAC hash chain

## Status

Accepted

- Date: 2026-11-25 (proposed in [PR #33](https://github.com/Oct8Hacker/financial-ledger-api/pull/33))
- Accepted: 2026-11-27, by team review in PR #41
- Owner: OmAghera
- Requirements: FR-3.5, FR-4.1, FR-4.8, FR-5.5 to FR-5.10, LD-5, LD-7, NFR-3, NFR-8, TQ-1, TBD-11
- Prepared using the repository ADR template and brain-query Mode B.
- Dependencies (accepted together in PR #41): [ADR-001](ADR-001-technology-stack.md), [ADR-002](ADR-002-concurrency.md) and [ADR-003](ADR-003-idempotency.md).
- Requirements baseline: [SRS v1.0](../srs.md), merged in PR #35.
- Idempotency coordination: [ADR-003](ADR-003-idempotency.md), accepted with this ADR in PR #41.

## Context

SRS v1.0 requires keyed hashes of ledger-entry contents and the preceding hash, a linear chain under concurrent posting, and verification in reconciliation. It requires independent checkpoints and reporting the first detected break. It documents an unanchored tail and compromised keys as detection limits. Reconciliation is read-only and compares all database data in one snapshot. A completed scan returns 200 with ok or mismatch. An incomplete scan returns a 5xx error.

The four brain notes under References support HMAC chaining, independent anchors, deterministic serialization, append-only database privileges and atomic chain-head updates.

ADR-001's Java/PostgreSQL stack and the ADR-002/003 lock rules were accepted together with this ADR in PR #41; they are prerequisites to implementing it.

**Decision drivers:** deterministic verification, linear concurrent inserts, rollback safety, useful failure evidence, independent anchors and measured scanning cost.

**Considered options:** A plain hash chain cannot meet the keyed-hash requirement. A global HMAC chain gives one insertion order. Per-account chains need cross-chain coordination and a different verification contract. A sequence number alone does not serialize reads and updates of the previous hash. Restricted fixed fields provide a simple canonical format. Key rotation and forward-secure key evolution remain outside v1.

## Decision

We will use one HMAC-SHA256 ledger chain with atomic head locking and independently retained checkpoints because this provides a deterministic posting order and detects changes without modifying the immutable ledger.

### Hash and canonical representation

Use HMAC-SHA256 with a full 32-byte output.

    entry_hash = HMAC-SHA256(K, prev_hash_bytes || UTF8(canonical_entry))
    canonical_entry = v1|1|chain_seq|entry_id|transaction_id|account_type|account_id|direction|amount|currency|created_at

**Decision (the team's choice, not from a source):** this exact format resolves the serialization question in the hash-chain note.

The literal v1 maps to persisted format_version = 1. The second field is the key ID, fixed at 1. Version and key ID are persisted and authenticated. Unknown versions or key IDs are invalid entry metadata and fail the chain check.

- Positive integers use ASCII digits without a sign, whitespace or leading zero. Amounts are exact minor units.
- UUIDs use lowercase canonical form. Account type is wallet or funding, direction is D or C, and currency is INR or USD.
- Timestamps use UTC, exactly six fractional digits and a final Z. The application assigns ledger created_at, truncates it to microseconds, and uses that same value for persistence and hashing; do not use DEFAULT now() for this field. This does not change ADR-003's database-clock lease timestamps.
- Hashes are binary 32-byte values. The first predecessor is 32 zero bytes.
- No newline, BOM or trailing separator is present. No field accepts the delimiter.
- Currency and account_type are read from the referenced ACCOUNT, are immutable at creation, and must agree with its wallet/funding specialization.
- SRS ledger-entry contents are covered. **ASSUMPTION:** Keep transaction metadata (type, reference_id, original_transfer_id and request_fingerprint) outside v1 canonical_entry. Foreign-key/unique constraints and transaction reconciliation check consistency, but do not cryptographically authenticate those fields against privileged edits. Expanding the MAC to cover transaction metadata is deferred to a separately versioned format; the team must review this explicit detection limit.

Schema decisions add unique positive chain_seq, non-null fields, supported version/key constraints and 32-byte hash constraints.

### Atomic append and lock agreement

Initialize one chain_head row with last_seq = 0 and last_hash = 32 zero bytes. Every successful deposit, transfer and reversal locks the head, allocates consecutive numbers from last_seq, hashes and inserts the debit followed by the credit, then advances the head. Commit entries, balances, transaction metadata and any completed idempotency response together. Rollback also restores allocated sequence numbers and the head, leaving no gap.

**Shared lock order** (reviewed and endorsed in [ADR-002](ADR-002-concurrency.md) section 2): affected account rows in ascending UUID order, then the chain head, then the final guarded idempotency update where applicable. Include funding accounts on deposits. Separate claim/takeover transactions touch only their key row and commit before acquiring account locks. Reversals enforce one reversal per original atomically.

Postings run at **Read Committed**, as decided in [ADR-002](ADR-002-concurrency.md) and required by ADR-003. After locking affected accounts and then the head, check the existing reference and business rules; insert the transaction row only after acquiring the head. This avoids the unique reference index creating a lock cycle with the head. Under Repeatable Read, a row changed while waiting can raise 40001 instead of returning its latest committed version. Reconciliation still uses read-only Repeatable Read.

A business rejection stores the completed 422 under the owner-token guard and commits without transaction rows, entries, balance changes or head advancement (FR-2.10). A same-fingerprint reference replay similarly commits the completed 200 without posting.

ADR-003 uses a final owner_token-guarded update. If it affects zero rows, roll back the entire posting, including the head. Re-read the key using ADR-003 section 4: a live owner yields 409 and a completed key follows the replay rules. If the row is gone, claim again, with at most 3 claim attempts per request; if it is still missing after the third attempt, return 503. The failed posting remains rolled back. The 30-second lease is ADR-003's tuning choice, to be checked in the load test (TBD-12); ADR-002 section 4 explains why the timeouts give no hard bound. Lease expiry alone cannot authorize two commits.

ADR-002 section 2 reviewed the original-transfer locks, uniqueness checks and implicit foreign-key locks and endorses this order. Integration tests must still exercise these paths and retry recovery when the posting service is implemented (Stage 3).

The posting role has INSERT/SELECT only on ledger entries and transactions: no UPDATE, DELETE or TRUNCATE, including through inherited roles. UPDATE is restricted to chain_head, the stored_balance column of accounts (column-level grant), and idempotency rows. Account identity, currency, type and creation time cannot be updated. Idempotency rows are not ledger history: the claim/recovery and expiry paths also need scoped INSERT/SELECT/DELETE privileges as decided in ADR-003. The application role must not own ledger tables or inherit owner/DDL privileges. Verification recomputes the chain and checks the cached head.

### Key lifecycle

Read LEDGER_HMAC_KEY as strict base64 requiring at least 32 decoded random bytes. Fail startup on missing or invalid material. Keep it separate from the admin key. Never store it in the ledger, return it or log it. Compare MAC bytes in constant time.

Retain the same protected key for the lifetime of persisted v1 data. A fresh test database can use a fresh key. Restarting against existing data must reuse its key. A wrong valid-length key causes verification failure. Losing the key requires operator recovery from its protected backup.

### Independent checkpoints

**ASSUMPTION:** Choose an operator-managed append-only checkpoint directory outside the database, with a separate writer identity. The API and database service identities cannot write or remove checkpoints. The API can read them. Logs and same-database rows may hold diagnostic copies. Verification uses the independently retained files.

The writer captures the previous independently retained checkpoint, then reads the primary in one read-only Repeatable Read transaction. It checks that anchor against the database and verifies sequence continuity, predecessor links and every HMAC from that anchor through the committed tip (from genesis on first publication). A missing anchor, mismatched hash or invalid suffix aborts publication and alerts the operator; never anchor an unverified tip. The writer requires protected access to the verification key, never database write access. After verification it records chain_seq, entry_id, entry_hash and recorded_at. Publish each immutable complete record atomically and preserve earlier records. The writer has read-only ledger access and exclusive checkpoint publication access. Retained files must have enforced immutable retention (or be held on independently administered off-host storage); ordinary append-only naming is insufficient. The publisher can create new records but cannot overwrite/delete retained ones. Its host administrator and key access remain inside the trust boundary.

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

An ordinary two-entry money movement needs two HMAC calculations, one per entry. The global head serializes every posting from head-lock acquisition through commit, including reference/business checks, transaction insertion, HMAC work, balance changes and final idempotency completion. Disjoint wallets can do validation and acquire account locks in parallel, but cannot finish this protected portion in parallel. This narrows ADR-001's different-wallet parallelism claim and creates a throughput bottleneck to measure. Reconciliation scans entries and captured checkpoints. NFR-3's five-second target must be measured on 100,000 entries including I/O and serialization. No benchmark has been run.

The checkpoint writer adds deployment permissions, retention and recovery work. Storage failure is visible to reconciliation. A host takeover able to alter keys and independent anchors is outside this protection boundary.

**Confirmation:** Planned application tests, not executed by this documentation PR.

- Golden canonical bytes and HMAC vectors, timestamp persistence round-trip, and each field changed separately.
- Old-row update, middle-row deletion, checkpointed-suffix deletion and complete ledger deletion. Assert first-break evidence.
- Empty genesis chain passes. Inaccessible or malformed checkpoint storage yields 503.
- Unanchored-tail deletion with and without rewinding the head exercises undetectable truncation and head_mismatch respectively.
- Concurrent deposits/transfers/reversals produce unique gap-free sequences. Failure before commit restores entries, balances and head.
- Rejected insufficient-funds request commits a completed 422; fund the wallet and retry the same key to confirm the same rejection, with no new entries.
- Checkpoint writer refuses a corrupted suffix or missing previous anchor and leaves retained checkpoints unchanged.
- Stale idempotency ownership makes final completion fail and rolls back the posting and head.
- A checkpoint published during a scan causes no false mismatch. All database checks use one snapshot.
- Validate keys, privileges, protected checkpoint permissions and secret-free logs.
- Measure NFR-3 and report environment and elapsed time.

**Revisit when:** measured head contention limits throughput, key rotation becomes required, or checkpoint deployment changes.

### Human review items

Accepted with ADR-001 to ADR-003 in PR #41. Still to be shown in implementation, not by this document: the lock and failure/retry interaction (integration tests), and the checkpoint permissions and 5-minute schedule (revisited after the load test, TBD-12).

## References

- [Ledger hash chain](../../brain/resources/ledger-hash-chain.md)
- [Immutable ledger and reversals](../../brain/resources/immutable-ledger-reversals.md)
- [Reconciliation](../../brain/resources/reconciliation.md)
- [Database locking](../../brain/resources/database-locking.md)
- [ADR-001 proposal, PR #31](https://github.com/Oct8Hacker/financial-ledger-api/pull/31)
- [SRS v1.0](../srs.md): the repository requirements baseline.
- [ADR-003](ADR-003-idempotency.md): claim, takeover, response fields and lock order.
