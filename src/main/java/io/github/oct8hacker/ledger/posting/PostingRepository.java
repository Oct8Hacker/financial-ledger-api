package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.posting.PostingOutcome.TransactionView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The SQL behind one posting transaction. Every method runs inside the caller's transaction. */
@Repository
class PostingRepository {

    /** An account row locked FOR UPDATE by this transaction (ADR-002 §2, lock 1). */
    record LockedAccount(UUID id, String type, String currency, long balance) {
    }

    private static final String VIEW = """
            SELECT t.id, t.type, t.reference_id, t.created_at, t.currency, t.original_transfer_id,
                   d.account_id AS debit_account_id, c.account_id AS credit_account_id, c.amount
            FROM transactions t
            JOIN ledger_entries d ON d.transaction_id = t.id AND d.direction = 'D'
            JOIN ledger_entries c ON c.transaction_id = t.id AND c.direction = 'C'
            WHERE t.id = ?
            """;

    private final JdbcTemplate db;

    PostingRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** ADR-002 §4: per wait and per statement, for this posting transaction only. */
    void setTimeouts() {
        db.execute("SET LOCAL lock_timeout = '2s'");
        db.execute("SET LOCAL statement_timeout = '5s'");
    }

    /** A wallet's currency, read without a lock: wallets never change type or currency (LD-2). */
    Optional<String> walletCurrency(UUID walletId) {
        return db.queryForList("SELECT currency FROM wallets WHERE account_id = ?", String.class, walletId)
                .stream().findFirst();
    }

    Optional<UUID> fundingAccount(String currency) {
        return db.queryForList("SELECT account_id FROM funding_accounts WHERE currency = ?", UUID.class, currency)
                .stream().findFirst();
    }

    /**
     * Locks the given accounts in ascending ID order, the first lock of ADR-002's global order. PostgreSQL
     * locks the rows as the sorted result is produced, so every posting takes them in the same order.
     */
    Map<UUID, LockedAccount> lockAccounts(Collection<UUID> ids) {
        String placeholders = String.join(", ", java.util.Collections.nCopies(ids.size(), "?"));
        Map<UUID, LockedAccount> locked = new HashMap<>();
        db.query("SELECT id, account_type, currency, stored_balance FROM accounts WHERE id IN (" + placeholders
                + ") ORDER BY id FOR UPDATE", (ResultSet row) -> {
                    UUID id = row.getObject("id", UUID.class);
                    locked.put(id, new LockedAccount(id, row.getString("account_type"), row.getString("currency"),
                            row.getLong("stored_balance")));
                }, ids.toArray());
        return locked;
    }

    void insertTransaction(UUID id, String type, String currency, String referenceId, byte[] fingerprint,
            UUID originalTransferId, Instant createdAt) {
        db.update("""
                INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint,
                    original_transfer_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, type, currency, referenceId, fingerprint, originalTransferId, Timestamp.from(createdAt));
    }

    /** Relative to the stored value, never a balance computed in Java (ADR-002 §3 step 7). */
    void addToBalance(UUID accountId, long delta) {
        db.update("UPDATE accounts SET stored_balance = stored_balance + ? WHERE id = ?", delta, accountId);
    }

    boolean isReversed(UUID transferId) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM transactions WHERE original_transfer_id = ?)", Boolean.class,
                transferId));
    }

    Optional<TransactionView> view(UUID transactionId) {
        return db.query(VIEW, (row, index) -> view(row), transactionId).stream().findFirst();
    }

    private static TransactionView view(ResultSet row) throws SQLException {
        return new TransactionView(row.getObject("id", UUID.class), row.getString("type"),
                row.getString("reference_id"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getString("currency"), row.getLong("amount"), row.getObject("debit_account_id", UUID.class),
                row.getObject("credit_account_id", UUID.class), row.getObject("original_transfer_id", UUID.class));
    }
}
