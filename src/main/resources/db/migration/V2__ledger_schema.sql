-- W1: the ledger schema (Stage 3), from the accepted ADR-002 (concurrency), ADR-003 (idempotency)
-- and ADR-004 (tamper evidence), docs/design.md (logical ER model) and the SRS LD-1 to LD-9.
--
-- Two database roles:
--   * the owner role runs Flyway and owns every table;
--   * the application role (${app_user}, created by AppRoleProvisioner before every migrate) gets
--     only the grants at the end of this file. Its name is checked to be a plain lower-case
--     identifier before Flyway substitutes it here, and it is quoted as well. It can never update, delete or truncate ledger entries or transactions
--     (FR-4.1), so the ledger is append-only even if the application has a bug.
--
-- Chain checkpoints are NOT stored here: ADR-004 keeps them outside PostgreSQL.

-- ---------------------------------------------------------------------------------------------
-- Users and accounts (LD-1 to LD-3)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE users (
    id          uuid        PRIMARY KEY,
    created_at  timestamptz NOT NULL
);

-- One row per wallet or funding account. Currency and type are fixed at creation (LD-2, LD-3);
-- the application role cannot update them (only stored_balance, see the grants below).
CREATE TABLE accounts (
    id              uuid        PRIMARY KEY,
    account_type    text        NOT NULL CHECK (account_type IN ('wallet', 'funding')),
    currency        text        NOT NULL CHECK (currency IN ('INR', 'USD')),
    -- Credits minus debits, in minor units (C-1, LD-8).
    stored_balance  bigint      NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    -- FR-1.11: a customer wallet never goes below zero; only funding accounts may (ADR-002 §5).
    CONSTRAINT accounts_wallet_not_negative CHECK (account_type = 'funding' OR stored_balance >= 0),
    -- Lets the specialization tables check that type and currency match.
    CONSTRAINT accounts_id_type_currency_key UNIQUE (id, account_type, currency)
);

-- A customer wallet: one per user per currency (FR-1.5).
CREATE TABLE wallets (
    account_id    uuid NOT NULL PRIMARY KEY,
    account_type  text NOT NULL DEFAULT 'wallet' CHECK (account_type = 'wallet'),
    currency      text NOT NULL,
    user_id       uuid NOT NULL REFERENCES users (id),
    CONSTRAINT wallets_account_fkey FOREIGN KEY (account_id, account_type, currency)
        REFERENCES accounts (id, account_type, currency),
    CONSTRAINT wallets_one_per_user_and_currency UNIQUE (user_id, currency)
);

-- The system funding account: one per supported currency (FR-1.6).
CREATE TABLE funding_accounts (
    account_id    uuid NOT NULL PRIMARY KEY,
    account_type  text NOT NULL DEFAULT 'funding' CHECK (account_type = 'funding'),
    currency      text NOT NULL UNIQUE,
    CONSTRAINT funding_accounts_account_fkey FOREIGN KEY (account_id, account_type, currency)
        REFERENCES accounts (id, account_type, currency)
);

-- ---------------------------------------------------------------------------------------------
-- Transactions and ledger entries (LD-4, LD-5)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE transactions (
    id                    uuid        PRIMARY KEY,
    type                  text        NOT NULL CHECK (type IN ('deposit', 'transfer', 'reversal')),
    currency              text        NOT NULL CHECK (currency IN ('INR', 'USD')),
    -- Deposits and transfers: client business reference, unique forever (FR-2.11) ...
    reference_id          text        UNIQUE CHECK (reference_id ~ '^[A-Za-z0-9_-]{1,64}$'),
    -- ... and the request fingerprint it is compared with (FR-2.12, ADR-003 §2).
    request_fingerprint   bytea       CHECK (octet_length(request_fingerprint) = 32),
    -- Reversals: the transfer they reverse. UNIQUE gives at most one reversal per transfer (FR-4.4).
    original_transfer_id  uuid        UNIQUE,
    -- Always 'transfer' for a reversal, so the foreign key below only accepts a transfer as the
    -- original (FR-4.5: a reversal or a deposit cannot be reversed) in the same currency.
    original_type         text        GENERATED ALWAYS AS
                                        (CASE WHEN original_transfer_id IS NULL THEN NULL
                                              ELSE 'transfer' END) STORED,
    created_at            timestamptz NOT NULL,
    CONSTRAINT transactions_id_type_currency_key UNIQUE (id, type, currency),
    CONSTRAINT transactions_original_fkey FOREIGN KEY (original_transfer_id, original_type, currency)
        REFERENCES transactions (id, type, currency),
    CONSTRAINT transactions_shape CHECK (
        (type IN ('deposit', 'transfer')
            AND reference_id IS NOT NULL AND request_fingerprint IS NOT NULL
            AND original_transfer_id IS NULL)
        OR (type = 'reversal'
            AND reference_id IS NULL AND request_fingerprint IS NULL
            AND original_transfer_id IS NOT NULL AND original_transfer_id <> id)
    )
);

-- Append-only. Each v1 money movement has exactly one debit and one credit. Every entry is
-- chained to the previous one with an HMAC (ADR-004); created_at is set by the application,
-- truncated to microseconds and hashed, so there is deliberately no DEFAULT now() here.
CREATE TABLE ledger_entries (
    id              uuid        PRIMARY KEY,
    transaction_id  uuid        NOT NULL REFERENCES transactions (id),
    account_id      uuid        NOT NULL REFERENCES accounts (id),
    direction       char(1)     NOT NULL CHECK (direction IN ('D', 'C')),
    amount          bigint      NOT NULL CHECK (amount > 0),
    chain_seq       bigint      NOT NULL UNIQUE CHECK (chain_seq > 0),
    -- UNIQUE keeps the chain linear: no two entries link to the same previous entry (FR-3.5).
    prev_hash       bytea       NOT NULL UNIQUE CHECK (octet_length(prev_hash) = 32),
    entry_hash      bytea       NOT NULL CHECK (octet_length(entry_hash) = 32),
    format_version  smallint    NOT NULL CHECK (format_version = 1),
    key_id          smallint    NOT NULL CHECK (key_id = 1),
    created_at      timestamptz NOT NULL,
    CONSTRAINT ledger_entries_one_debit_one_credit UNIQUE (transaction_id, direction)
);

-- A wallet's entries in chain order, for GET /v1/wallets/{id}/transactions (FR-1.12, IF-8).
CREATE INDEX ledger_entries_account_seq_idx ON ledger_entries (account_id, chain_seq);

-- The tip of the hash chain: one row, locked by every posting until commit (ADR-004).
CREATE TABLE chain_head (
    id         smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    last_seq   bigint   NOT NULL CHECK (last_seq >= 0),
    last_hash  bytea    NOT NULL CHECK (octet_length(last_hash) = 32)
);

-- ---------------------------------------------------------------------------------------------
-- Idempotency records (LD-6, ADR-003 §3). Not ledger data: rows expire after 24 hours.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE idempotency_keys (
    key_hash           bytea       PRIMARY KEY CHECK (octet_length(key_hash) = 32),
    fingerprint        bytea       NOT NULL CHECK (octet_length(fingerprint) = 32),
    status             text        NOT NULL CHECK (status IN ('in_progress', 'completed')),
    owner_token        uuid        NOT NULL,
    locked_until       timestamptz NOT NULL,
    response_status    smallint    CHECK (response_status BETWEEN 100 AND 599),
    response_body      text,
    response_location  text,
    -- Lease and expiry times use the database clock (ADR-003 §5).
    created_at         timestamptz NOT NULL DEFAULT now(),
    completed_at       timestamptz,
    CONSTRAINT idempotency_keys_status_shape CHECK (
        (status = 'in_progress' AND response_status IS NULL AND response_body IS NULL
            AND response_location IS NULL AND completed_at IS NULL)
        -- A completed key keeps the exact response bytes for replay (FR-2.4, ADR-003 §3).
        OR (status = 'completed' AND response_status IS NOT NULL AND response_body IS NOT NULL
            AND completed_at IS NOT NULL)
    )
);

-- The hourly expiry job deletes by age (ADR-003 §7).
CREATE INDEX idempotency_keys_created_at_idx ON idempotency_keys (created_at);

-- ---------------------------------------------------------------------------------------------
-- Seed data
-- ---------------------------------------------------------------------------------------------

-- One funding account per supported currency (FR-1.6), starting at zero.
WITH seeded AS (
    INSERT INTO accounts (id, account_type, currency)
    VALUES (gen_random_uuid(), 'funding', 'INR'), (gen_random_uuid(), 'funding', 'USD')
    RETURNING id, currency
)
INSERT INTO funding_accounts (account_id, currency)
SELECT id, currency FROM seeded;

-- The genesis head: sequence 0 and 32 zero bytes (ADR-004).
INSERT INTO chain_head (id, last_seq, last_hash) VALUES (1, 0, decode(repeat('00', 32), 'hex'));

-- ---------------------------------------------------------------------------------------------
-- Grants for the application role. Nothing else is granted, so in particular there is no
-- UPDATE, DELETE or TRUNCATE on ledger_entries or transactions (FR-4.1, ADR-004).
-- ---------------------------------------------------------------------------------------------

GRANT USAGE ON SCHEMA public TO "${app_user}";

GRANT SELECT, INSERT ON users, wallets TO "${app_user}";
GRANT SELECT, INSERT ON accounts TO "${app_user}";
-- Only the balance may change; type, currency and creation time are fixed (ADR-004).
-- This column privilege also allows SELECT ... FOR UPDATE on accounts (ADR-002 §2).
GRANT UPDATE (stored_balance) ON accounts TO "${app_user}";
GRANT SELECT ON funding_accounts TO "${app_user}";

GRANT SELECT, INSERT ON transactions, ledger_entries TO "${app_user}";
GRANT SELECT, UPDATE ON chain_head TO "${app_user}";

GRANT SELECT, INSERT, UPDATE, DELETE ON idempotency_keys TO "${app_user}";
