package io.github.oct8hacker.ledger.wallet;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL for users, wallets and a wallet's ledger entries (W2, LD-1 to LD-3, LD-5). */
@Repository
class WalletRepository {

    record WalletRow(UUID id, UUID userId, String currency, long balance, Instant createdAt) {
    }

    record EntryRow(UUID entryId, UUID transactionId, String type, String direction, long amount, String currency,
                    Instant createdAt, long sequence) {
    }

    private final JdbcTemplate db;

    WalletRepository(JdbcTemplate db) {
        this.db = db;
    }

    void insertUser(UUID id, Instant createdAt) {
        db.update("INSERT INTO users (id, created_at) VALUES (?, ?)", id, Timestamp.from(createdAt));
    }

    boolean userExists(UUID id) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE id = ?)",
                Boolean.class, id));
    }

    boolean walletExists(UUID userId, String currency) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM wallets WHERE user_id = ? AND currency = ?)", Boolean.class,
                userId, currency));
    }

    /** One account row and its wallet row; the schema enforces type, currency and one per user (FR-1.5). */
    void insertWallet(UUID id, UUID userId, String currency, Instant createdAt) {
        db.update("INSERT INTO accounts (id, account_type, currency, created_at) VALUES (?, 'wallet', ?, ?)", id,
                currency, Timestamp.from(createdAt));
        db.update("INSERT INTO wallets (account_id, currency, user_id) VALUES (?, ?, ?)", id, currency, userId);
    }

    /** Only customer wallets: funding accounts are never exposed (FR-1.12). */
    Optional<WalletRow> findWallet(UUID id) {
        return db.query("""
                SELECT a.id, w.user_id, a.currency, a.stored_balance, a.created_at
                FROM wallets w JOIN accounts a ON a.id = w.account_id
                WHERE w.account_id = ?
                """, (row, index) -> new WalletRow(row.getObject("id", UUID.class),
                        row.getObject("user_id", UUID.class), row.getString("currency"),
                        row.getLong("stored_balance"), instant(row, "created_at")), id).stream().findFirst();
    }

    /**
     * Newest first, strictly before {@code beforeSequence}. Uses the {@code (account_id, chain_seq)} index from
     * W1, so each page is one index range scan however long the history is.
     */
    List<EntryRow> entries(UUID walletId, long beforeSequence, int limit) {
        return db.query("""
                SELECT e.id, e.transaction_id, t.type, e.direction, e.amount, a.currency, e.created_at, e.chain_seq
                FROM ledger_entries e
                JOIN transactions t ON t.id = e.transaction_id
                JOIN accounts a ON a.id = e.account_id
                WHERE e.account_id = ? AND e.chain_seq < ?
                ORDER BY e.chain_seq DESC
                LIMIT ?
                """, (row, index) -> new EntryRow(row.getObject("id", UUID.class),
                        row.getObject("transaction_id", UUID.class), row.getString("type"),
                        row.getString("direction"), row.getLong("amount"), row.getString("currency"),
                        instant(row, "created_at"), row.getLong("chain_seq")), walletId, beforeSequence, limit);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }
}
