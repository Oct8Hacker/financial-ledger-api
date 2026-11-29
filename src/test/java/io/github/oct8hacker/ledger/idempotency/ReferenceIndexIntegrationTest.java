package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.oct8hacker.ledger.chain.LedgerChain;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class ReferenceIndexIntegrationTest {
    @Autowired
    private ReferenceIndex references;
    @Autowired
    private LedgerChain chain;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;

    @ParameterizedTest
    @ValueSource(strings = {"deposit", "transfer"})
    void findsOriginalTransactionAndFingerprintInTheCallerTransaction(String type) {
        UUID id = UUID.randomUUID();
        String referenceId = "order-" + UUID.randomUUID();
        var createdAt = OffsetDateTime.parse("2026-11-28T23:59:12.123456+05:30");
        byte[] fingerprint = RequestFingerprint.fromValidatedRequest(
                "POST", "/v1/test", Map.of("reference_id", referenceId, "amount", 125L)).hash();

        new TransactionTemplate(manager).executeWithoutResult(status -> {
            chain.lockHead();
            db.update("""
                    INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint, created_at)
                    VALUES (?, ?, 'INR', ?, ?, ?)
                    """, id, type, referenceId, fingerprint, createdAt);

            assertThat(references.find(referenceId)).hasValueSatisfying(transaction -> {
                assertThat(transaction.id()).isEqualTo(id);
                assertThat(transaction.type()).isEqualTo(type);
                assertThat(transaction.currency()).isEqualTo("INR");
                assertThat(transaction.referenceId()).isEqualTo(referenceId);
                assertThat(transaction.createdAt()).isEqualTo(createdAt.toInstant());
                assertThat(transaction.requestFingerprint()).containsExactly(fingerprint);
            });
            status.setRollbackOnly();
        });
    }

    @Test
    void returnsEmptyForMissingReference() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            chain.lockHead();
            assertThat(references.find(UUID.randomUUID().toString())).isEmpty();
        });
    }

    @Test
    void rejectsLookupOutsideAnExistingTransaction() {
        String referenceId = UUID.randomUUID().toString();
        assertThatThrownBy(() -> references.find(referenceId)).isInstanceOf(IllegalTransactionStateException.class);
    }
}
