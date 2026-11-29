---
title: Tamper Evidence with Hash Chains
type: research
author: Oct8Hacker
created: 2026-11-04
updated: 2026-11-30
tags: [tamper-evidence, hash-chain, hmac, audit-log, ledger, security]
requirements: [FR-3, FR-4, FR-5, TQ-1]
sources:
  - https://en.wikipedia.org/wiki/Hash_chain
  - https://bitcoin.org/bitcoin.pdf
  - https://www.schneier.com/academic/paperfiles/paper-auditlogs.pdf
  - https://www.rfc-editor.org/rfc/rfc2104
status: draft
---

# Tamper Evidence with Hash Chains

**Summary:** If every ledger row stores a hash of its own contents **plus the previous row's hash**, then changing, inserting or deleting any old row breaks every hash after it, and a verify step that recomputes the chain finds the break. A plain hash chain can be rebuilt by anyone with write access, though. A secret key (HMAC) and publishing the latest hash outside the database close most of that gap. A hash chain **detects** tampering after the fact; it does not prevent it.

## Key points

### What a hash chain is (Wikipedia)
- **Definition:** applying a cryptographic hash function to data again and again: `h(h(h(h(x))))` is a chain of length 4, written h⁴(x).
- **Original use, one-time passwords (Lamport, 1981):** the server stores h¹⁰⁰⁰(password); the user logs in with h⁹⁹⁹(password); the server hashes it once, compares, then stores h⁹⁹⁹ for next time. An eavesdropper can't reuse a value or work backwards, because hash functions are one-way.
- **Recording order:** hashing successive pieces of data into the chain records the **chronology** of when data existed (used for non-repudiation).
- **Binary hash chains** combine two hashes into a third and are the building block of Merkle (hash) trees.
- **Hash chain vs blockchain:** both link items with a cryptographic hash. A blockchain (e.g. Bitcoin) adds rules for **distributed agreement** on a public ledger. We don't need that part.

### Chained timestamps and proof-of-work (Bitcoin whitepaper, Nakamoto 2008)
- **Timestamp server (section 3):** take a hash of a block of items and **publish it widely**, e.g. in a newspaper. "Each timestamp includes the previous timestamp in its hash, forming a chain", so every new timestamp reinforces the ones before it. Publishing proves the data existed at that time.
- **Block structure (section 4):** each block holds its transactions, a nonce, and the **previous block's hash**. Changing an old block changes its hash, which breaks the link from the next block, and so on to the end.
- **Why rewriting is hard in Bitcoin:** proof-of-work (finding a nonce that makes the SHA-256 hash start with enough zero bits). To change a past block, an attacker must redo the work for that block **and every block after it**, and overtake the honest network.
- **Network rules (section 5):** a node only accepts a block if all its transactions are valid and not already spent, and shows acceptance by building the next block on that block's hash.
- **Background (section 2):** a coin is a chain of digital signatures, each owner signing a hash of the previous transaction. Bitcoin's goal is preventing double-spending **without a trusted central party**. Our ledger *is* the trusted central party, so we only need the chaining idea, not proof-of-work or consensus.

### Secure audit logs (Schneier & Kelsey, 1999)
- **Problem:** a log is kept on a machine (U) that might be taken over by an attacker. We want entries written **before** the takeover to be impossible to read, change or delete without that being detected when U next talks to a trusted machine (T).
- **Limits of any solution** (the paper is explicit about these):
  1. Nothing protects entries written **after** the attacker controls the machine; it will log whatever the attacker wants.
  2. **Cryptography can't stop deletion**; that needs write-once hardware (WORM disk, paper printout). It can only make deletion **detectable**.
  3. Detection only happens once the log reaches the trusted machine.
- **How each entry is built** (simplified):
  - `Y_j = hash(Y_(j-1), encrypted data_j, type_j)`: the **hash chain** value, linking each entry to all earlier ones. The first `Y` is a fixed starting value (twenty zero bytes in the paper).
  - `Z_j = MAC(A_j, Y_j)`: a keyed MAC of the chain value, using the current secret key `A_j`.
  - `A_(j+1) = hash("Increment Hash", A_j)`: after each entry the key is hashed forward and the old key is **irretrievably deleted**. An attacker who takes over later only gets the current key and can't forge MACs for earlier entries. (This is called forward security; the paper doesn't use the term.)
- **Verification:** the trusted machine knows the starting key, so it can recompute every key, MAC and chain value. A partly trusted verifier can walk the chain values and check them one by one; authenticating the **last** chain value authenticates **everything before it**.
- **What an attacker can still do:** delete a block of entries or the whole log, but **not undetectably**; and they can't create valid entries for the past. An "abnormal shutdown" marker separates a crash from someone truncating the log.
- **Forensics:** if verification finds an invalid entry, everything after the last valid one is suspect, and everything before the first invalid one can be trusted.
- **Main limitation (conclusion):** an attacker who takes over and simply **keeps logging normally**, changing nothing old, isn't detected by the chain at all.

### HMAC (RFC 2104, Krawczyk, Bellare & Canetti, 1997)
- **What it is:** a message authentication code built from any cryptographic hash function plus a **secret key**. Only someone with the key can produce or check a valid value, so it protects integrity against anyone without the key.
- **Definition:** `HMAC(K, text) = H(K XOR opad, H(K XOR ipad, text))`, where `ipad` and `opad` are fixed padding bytes (`0x36` and `0x5C` repeated). It uses the hash function unchanged, so any standard library implementation can be used.
- **Keys:**
  - At least as long as the hash output (`L` bytes); shorter keys are "strongly discouraged".
  - Chosen at random (or from a cryptographically strong generator).
  - **Refreshed periodically**, which limits the damage if a key leaks.
  - Precomputed intermediate values must be protected like the key itself.
- **Truncation:** the output may be cut to `t` bits, but not below half the hash length or 80 bits.
- **Security** depends on the underlying hash function; implementers should watch for new attacks and be ready to replace the hash.

## How it applies to our project

- **Why we need this on top of [[immutable-ledger-reversals]]:** that note *prevents* edits (no `UPDATE`/`DELETE` grants in PostgreSQL, triggers in SQLite). But the database owner or a superuser can still bypass grants or drop triggers. The hash chain is the second layer: it *detects* any change that gets through (FR-4). Prevention plus detection.
- **Proposed row hash** (*our design from these sources, to confirm in an ADR*):
  - `row_hash = HMAC-SHA256(key, previous_row_hash || canonical(row fields))`
  - The row fields cover everything that matters: entry ID, transfer ID, wallet ID, debit/credit, amount in minor units, currency, and created time.
  - The first row uses a fixed starting value (all zeros), like the paper's `Y_0`.
  - SHA-256 rather than RFC 2104's MD5/SHA-1 examples (see Open questions).
- **Why HMAC and not plain SHA-256:** with a plain hash, anyone who can write to the database can change a row and **recompute every later hash**, leaving a perfectly valid chain. With HMAC they also need the key. The key lives outside the database (an environment variable), is at least 32 bytes, random, and never logged or committed (AGENTS.md rule 3).
- **Anchoring (from Bitcoin's timestamp server):** periodically record a **checkpoint**, the **row ID and its `row_hash`**, somewhere the database can't change (e.g. the reconciliation report or an external log). Verification then checks that the row with that ID still exists and still has that hash. Comparing against a specific row, not the current head, means normal new transfers don't raise a false alarm.
  - **Limitation: the unanchored tail.** A checkpoint only protects history **up to that row**. If row 100 is anchored, someone with write access could add and then delete rows 101–110 and nothing would detect it. Rows after the latest checkpoint are only as safe as the chain and the key. More frequent checkpoints shrink this window; they can't remove it.
- **Verify step (FR-5):** walk the ledger in insertion order, recompute each `row_hash` from the previous one, and compare with the stored value. The first mismatch is the **first detected break in the chain**, not necessarily the row that was tampered with:
  - A **changed** row fails at that row (its contents no longer match its stored hash).
  - A **deleted** row makes verification fail at the **next** row, which wasn't touched (its stored hash was built on the missing row).
  - Rows before the first break can be trusted **only while the HMAC key has stayed secret**. Anyone with the key and write access can rebuild the whole chain consistently, so a clean verify run says nothing about a leaked key. (Schneier & Kelsey's stronger "everything before the first invalid entry is genuine" relies on their evolving keys, where old keys are deleted.)

  Report the result in the reconciliation response alongside credits = debits and balances = ledger sums. The PDF doesn't prescribe a separate verify endpoint, so adding it to reconciliation is our choice ([[financial-ledger-project-requirements]]).
- **Concurrency (FR-3), our observation:** each row needs the hash of the row before it, so ledger inserts must happen **in a single, strict order**. Two transfers committing at once must not both read the same previous hash, or the chain **forks**. A sequence alone doesn't prevent this: it gives each row a distinct number, but not a coordinated read of the previous hash (pointed out by OmAghera in the review of #15). **Reading the chain head, writing the new ledger rows and advancing the head must happen atomically, in the same transaction.** The exact mechanism (e.g. locking a single chain-head row) is an ADR decision; see [[database-locking]].
- **Deterministic serialization:** the same row must always produce the same bytes before hashing (field order, number format, timestamp format). Otherwise the verify step reports false tampering. This is the same problem as the idempotency fingerprint ([[idempotency-keys]]).
- **Reversals stay in the chain:** a correction is a new entry ([[immutable-ledger-reversals]]), so the original and its reversal are both chained. The history is complete and visible.
- **Tests (TQ-1):**
  - Unit tests: the hash of a known row is stable; changing any field changes the hash.
  - Change one old row directly in the database → verify fails **at that row**.
  - Delete a middle row → verify fails at the **next** row (the first detected break), not at the deleted one.
  - Delete rows up to and including an anchored checkpoint → caught, because the checkpoint row is missing or its hash differs.
  - Add and then delete rows **after** the latest checkpoint → **not detected**. This test documents the known limit instead of expecting a failure.
  - Two concurrent transfers → both rows chain correctly, one after the other; no two rows share the same previous hash (no fork).
  - Recompute the whole chain with plain SHA-256 but not the key → HMAC verification still fails.

## Open questions

- **Key rotation:** RFC 2104 says to refresh keys periodically, but old rows must stay verifiable. Do we store a key ID on each row, re-sign the chain, or keep one key for v1?
- **Forward-secure keys:** should we evolve the key after each entry like Schneier & Kelsey (`A_(j+1) = hash(A_j)`, old key deleted)? It protects older rows if the server is taken over, but the verifier then needs the starting key. Probably v2.
- **Where to store checkpoints,** and how often: every reconciliation run, daily, or after each transfer? More often means a smaller unprotected tail.
- **One chain for the whole ledger, or one per wallet?** One chain is simplest but serializes every insert; per-wallet chains allow parallel transfers but a transfer touches two wallets.
- **Outdated examples in RFC 2104:** it dates from 1997 and its examples use MD5 and SHA-1, which are no longer recommended for new designs. It even suggests MD5 for speed. The HMAC construction itself is still standard; we pair it with SHA-256. A current source on hash choice (e.g. NIST FIPS 180-4) has not been ingested.
- **Wikipedia caveats:** the article is flagged for needing more citations, and its main definition (h applied repeatedly to one value, as in one-time passwords) differs from the ledger-style "previous hash + new data" chain, which comes from the Bitcoin paper and Schneier & Kelsey.
- **Canonical serialization format:** a fixed field order of our own, or a standard such as RFC 8785 (JSON Canonicalization, not ingested)?

## Sources
- Wikipedia, "Hash chain". https://en.wikipedia.org/wiki/Hash_chain
- Satoshi Nakamoto, "Bitcoin: A Peer-to-Peer Electronic Cash System", 2008. https://bitcoin.org/bitcoin.pdf
- Bruce Schneier and John Kelsey, "Secure Audit Logs to Support Computer Forensics", Counterpane Systems, c. 1999; the PDF has no date (it cites 1999 work, and a version appeared at USENIX Security 1998). https://www.schneier.com/academic/paperfiles/paper-auditlogs.pdf
- H. Krawczyk, M. Bellare, R. Canetti, "HMAC: Keyed-Hashing for Message Authentication", RFC 2104, IETF, February 1997. https://www.rfc-editor.org/rfc/rfc2104

## Links
- Project: [[stage-1-requirements]]
- Requirements: [[financial-ledger-project-requirements]] (FR-4 tamper evidence, FR-5 reconciliation)
- Related: [[immutable-ledger-reversals]] (prevention layer), [[idempotency-keys]] (deterministic hashing), [[double-entry-bookkeeping]]
- Related: [[database-locking]] (chain-head coordination)
- Related: [[acid-transactions]] (atomic chain-head update)

- Cited by [Stage 2 design](../../docs/design.md)
- Cited by [ADR-004](../../docs/adr/ADR-004-tamper-evidence.md)
- Walkthrough: [FR-5 reconciliation and hash-chain trace](../../docs/fr-5-walkthrough.md).
