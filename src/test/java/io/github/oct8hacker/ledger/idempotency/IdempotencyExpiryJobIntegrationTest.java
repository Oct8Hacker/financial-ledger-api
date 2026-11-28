package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class IdempotencyExpiryJobIntegrationTest {
    @Autowired
    private IdempotencyExpiryJob job;
    @Autowired
    private ReferenceIndex references;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;
    @Autowired
    private Environment environment;

    @Test
    void applicationRoleExpiresBothStatusesStrictlyBeforeTheCutoffAndPreservesReferences() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            // PostgreSQL now() stays fixed for this transaction, including the job's DELETE.
            status.setRollbackOnly();
            assertThat(db.queryForObject("SELECT current_user", String.class))
                    .isEqualTo(environment.getRequiredProperty("spring.datasource.username"));
            assertThat(db.queryForObject("""
                    SELECT current_user <> pg_get_userbyid(relowner)
                    FROM pg_class WHERE oid = 'idempotency_keys'::regclass
                    """, Boolean.class)).isTrue();

            OffsetDateTime cutoff = db.queryForObject("SELECT now() - interval '24 hours'",
                    (row, index) -> row.getObject(1, OffsetDateTime.class));
            UUID originalId = UUID.randomUUID();
            String referenceId = "order-" + originalId;
            byte[] fingerprint = new byte[32];
            Arrays.fill(fingerprint, (byte) 7);
            db.update("""
                    INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint, created_at)
                    VALUES (?, 'transfer', 'INR', ?, ?, ?)
                    """, originalId, referenceId, fingerprint, cutoff.minusDays(1));

            byte[] oldPending = insertClaim(cutoff.minusNanos(1_000), false, fingerprint, null);
            byte[] oldCompleted = insertClaim(cutoff.minusNanos(1_000), true, fingerprint, originalId);
            byte[] cutoffPending = insertClaim(cutoff, false, fingerprint, null);
            byte[] cutoffCompleted = insertClaim(cutoff, true, fingerprint, originalId);
            byte[] newPending = insertClaim(cutoff.plusNanos(1_000), false, fingerprint, null);
            byte[] newCompleted = insertClaim(cutoff.plusNanos(1_000), true, fingerprint, originalId);

            job.deleteExpired();

            assertThat(storedStatus(oldPending)).isNull();
            assertThat(storedStatus(oldCompleted)).isNull();
            assertThat(storedStatus(cutoffPending)).isEqualTo("in_progress");
            assertThat(storedStatus(cutoffCompleted)).isEqualTo("completed");
            assertThat(storedStatus(newPending)).isEqualTo("in_progress");
            assertThat(storedStatus(newCompleted)).isEqualTo("completed");
            assertThat(references.find(referenceId)).hasValueSatisfying(original -> {
                assertThat(original.id()).isEqualTo(originalId);
                assertThat(original.requestFingerprint()).containsExactly(fingerprint);
            });
        });
    }

    private byte[] insertClaim(OffsetDateTime createdAt, boolean completed, byte[] fingerprint, UUID originalId) {
        byte[] keyHash = IdempotencyKey.parse(UUID.randomUUID().toString()).hash();
        db.update("""
                INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, created_at, locked_until,
                    response_status, response_body, response_location, completed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, keyHash, fingerprint, completed ? "completed" : "in_progress", UUID.randomUUID(),
                createdAt, createdAt.plusSeconds(30), completed ? 201 : null,
                completed ? "{\"id\":\"" + originalId + "\"}" : null,
                completed ? "/v1/transfers/" + originalId : null, completed ? createdAt.plusSeconds(1) : null);
        return keyHash;
    }

    private String storedStatus(byte[] keyHash) {
        return db.queryForList("SELECT status FROM idempotency_keys WHERE key_hash = ?", String.class, keyHash)
                .stream().findFirst().orElse(null);
    }
}
