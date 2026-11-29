package io.github.oct8hacker.ledger.idempotency;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIdempotencyRepository {
    record ExistingClaim(byte[] fingerprint, boolean expired, StoredResponse response) {}

    private final JdbcTemplate db;

    JdbcIdempotencyRepository(JdbcTemplate db) {
        this.db = db;
    }

    boolean insert(Claim claim) {
        return db.update("""
                INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until)
                VALUES (?, ?, 'in_progress', ?, now() + interval '30 seconds')
                ON CONFLICT (key_hash) DO NOTHING
                """, claim.keyHash(), claim.fp().hash(), claim.ownerToken()) == 1;
    }

    Optional<ExistingClaim> find(byte[] keyHash) {
        return db.query("""
                SELECT fingerprint, locked_until < now() AS expired, status,
                       response_status, response_body, response_location
                FROM idempotency_keys WHERE key_hash = ?
                """, (row, index) -> {
                    StoredResponse response = null;
                    if ("completed".equals(row.getString("status"))) {
                        response = new StoredResponse(row.getInt("response_status"),
                                row.getString("response_body").getBytes(StandardCharsets.UTF_8),
                                row.getString("response_location"));
                    }
                    return new ExistingClaim(row.getBytes("fingerprint"), row.getBoolean("expired"), response);
                }, keyHash).stream().findFirst();
    }

    boolean takeOver(Claim claim) {
        return db.update("""
                UPDATE idempotency_keys
                SET owner_token = ?, locked_until = now() + interval '30 seconds'
                WHERE key_hash = ? AND fingerprint = ? AND status = 'in_progress' AND locked_until < now()
                """, claim.ownerToken(), claim.keyHash(), claim.fp().hash()) == 1;
    }

    boolean complete(Claim claim, StoredResponse response) {
        return db.update("""
                UPDATE idempotency_keys
                SET status = 'completed', response_status = ?, response_body = ?,
                    response_location = ?, completed_at = now()
                WHERE key_hash = ? AND owner_token = ? AND status = 'in_progress'
                """, response.status(), new String(response.body(), StandardCharsets.UTF_8),
                response.location(), claim.keyHash(), claim.ownerToken()) == 1;
    }

    boolean deleteInProgress(Claim claim) {
        return db.update("""
                DELETE FROM idempotency_keys
                WHERE key_hash = ? AND owner_token = ? AND status = 'in_progress'
                """, claim.keyHash(), claim.ownerToken()) == 1;
    }

    void deleteExpired() {
        db.update("""
                DELETE FROM idempotency_keys
                WHERE created_at < now() - interval '24 hours'
                """);
    }
}
