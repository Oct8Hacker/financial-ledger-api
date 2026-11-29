package io.github.oct8hacker.ledger.idempotency;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ReferenceIndex {
    private final JdbcTemplate db;

    ReferenceIndex(JdbcTemplate db) {
        this.db = db;
    }

    /** The posting caller holds the chain-head lock before looking up a reference. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ExistingTransaction> find(String referenceId) {
        return db.query("""
                SELECT id, type, currency, reference_id, created_at, request_fingerprint
                FROM transactions WHERE reference_id = ?
                """, (row, index) -> new ExistingTransaction(
                        row.getObject("id", UUID.class), row.getString("type"), row.getString("currency"),
                        row.getString("reference_id"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getBytes("request_fingerprint")), referenceId).stream().findFirst();
    }
}
