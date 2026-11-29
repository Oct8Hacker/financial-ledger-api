package io.github.oct8hacker.ledger.api;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads one transfer with its entries and its reversal, if any, in a single statement (FR-2.14, FR-4.7).
 * Only rows of type {@code transfer} are returned: a deposit or reversal ID or reference reads as not found.
 * The reversal is found through its {@code original_transfer_id}; the transfer row itself never changes.
 */
@Repository
class TransferReads {
    private static final String SELECT = """
            SELECT t.id, t.reference_id, t.created_at, t.currency, d.account_id AS source_wallet_id,
                   c.account_id AS destination_wallet_id, c.amount, r.id AS reversal_id
            FROM transactions t
            JOIN ledger_entries d ON d.transaction_id = t.id AND d.direction = 'D'
            JOIN ledger_entries c ON c.transaction_id = t.id AND c.direction = 'C'
            LEFT JOIN transactions r ON r.original_transfer_id = t.id
            WHERE t.type = 'transfer' AND\s""";

    private final JdbcTemplate db;

    TransferReads(JdbcTemplate db) {
        this.db = db;
    }

    Optional<Transfer> byId(UUID id) {
        return db.query(SELECT + "t.id = ?", TransferReads::transfer, id).stream().findFirst();
    }

    Optional<Transfer> byReference(String referenceId) {
        return db.query(SELECT + "t.reference_id = ?", TransferReads::transfer, referenceId).stream().findFirst();
    }

    private static Transfer transfer(ResultSet row, int index) throws SQLException {
        return new Transfer(
                new PostingResponseRenderer.TransactionValues(row.getObject("id", UUID.class),
                        row.getString("reference_id"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getString("currency")),
                row.getObject("source_wallet_id", UUID.class),
                new PostingResponseRenderer.CreditEntry(row.getObject("destination_wallet_id", UUID.class),
                        row.getLong("amount")),
                row.getObject("reversal_id", UUID.class));
    }

    /** A transfer as read back; {@code reversalId} is null until the transfer is reversed. */
    record Transfer(PostingResponseRenderer.TransactionValues transaction, UUID sourceWalletId,
            PostingResponseRenderer.CreditEntry credit, UUID reversalId) {}
}
