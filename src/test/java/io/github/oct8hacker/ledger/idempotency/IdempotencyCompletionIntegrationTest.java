package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class IdempotencyCompletionIntegrationTest {
    private static final RequestFingerprint FINGERPRINT =
            RequestFingerprint.fromValidatedRequest("POST", "/v1/transfers", Map.of("amount", 100L));
    private static final byte[] BODY = "{ \"label\": \"café 東京 💸\" }\n".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private IdempotencyService claims;
    @Autowired
    private IdempotencyCompletion completion;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;

    private final IdempotencyKey key = IdempotencyKey.parse(UUID.randomUUID().toString());

    @AfterEach
    void deleteClaim() {
        db.update("DELETE FROM idempotency_keys WHERE key_hash = ?", key.hash());
    }

    @Test
    void rejectsCompletionWithoutAnExistingTransaction() {
        Claim claim = claim();

        assertThatThrownBy(() -> completion.complete(claim, new StoredResponse(201, BODY, null)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(claims.claim(key, FINGERPRINT, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "/v1/transfers/example")
    void storesAndReplaysExactUtf8BytesAndNullableLocation(String location) {
        Claim claim = claim();
        int responseStatus = location == null ? 422 : 201;
        var response = new StoredResponse(responseStatus, BODY, location);

        transaction().executeWithoutResult(status -> {
            completion.complete(claim, response);
            assertThat(db.queryForObject("""
                    SELECT completed_at = now() FROM idempotency_keys WHERE key_hash = ?
                    """, Boolean.class, key.hash())).isTrue();
        });

        var result = claims.claim(key, FINGERPRINT, new ClaimBudget());
        assertThat(result).isInstanceOfSatisfying(ClaimResult.Replay.class, replay -> {
            assertThat(replay.response().status()).isEqualTo(responseStatus);
            assertThat(replay.response().body()).containsExactly(BODY);
            assertThat(replay.response().location()).isEqualTo(location);
        });
    }

    @Test
    void staleOwnerMarksThePostingTransactionForRollbackEvenIfTheCallerCatchesTheException() {
        Claim stale = claim();
        db.update("UPDATE idempotency_keys SET locked_until = now() - interval '1 day' WHERE key_hash = ?",
                key.hash());
        Claim current = claim();
        assertThat(current.ownerToken()).isNotEqualTo(stale.ownerToken());
        UUID postingId = UUID.randomUUID();

        assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
            db.update("""
                    INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint, created_at)
                    VALUES (?, 'transfer', 'INR', ?, ?, now())
                    """, postingId, postingId.toString(), FINGERPRINT.hash());
            assertThatThrownBy(() -> completion.complete(stale, new StoredResponse(201, BODY, null)))
                    .isInstanceOf(ClaimLostException.class);
        })).isInstanceOf(UnexpectedRollbackException.class);

        assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE id = ?", Long.class, postingId))
                .isZero();
        assertThat(db.queryForObject("""
                SELECT status = 'in_progress' AND owner_token = ? AND completed_at IS NULL
                FROM idempotency_keys WHERE key_hash = ?
                """, Boolean.class, current.ownerToken(), key.hash())).isTrue();
    }

    @Test
    void completedClaimCannotBeOverwrittenByTheSameOwner() {
        var budget = new ClaimBudget();
        Claim claim = ((ClaimResult.Claimed) claims.claim(key, FINGERPRINT, budget)).claim();
        transaction().executeWithoutResult(status -> completion.complete(claim, new StoredResponse(201, BODY, null)));

        assertThatThrownBy(() -> transaction().executeWithoutResult(status ->
                completion.complete(claim, new StoredResponse(422, BODY, null))))
                .isInstanceOf(ClaimLostException.class);
        assertThat(claims.claim(key, FINGERPRINT, budget)).isInstanceOfSatisfying(ClaimResult.Replay.class,
                replay -> assertThat(replay.response().status()).isEqualTo(201));
    }

    @Test
    void databaseConstraintErrorsPropagate() {
        Claim claim = claim();

        assertThatThrownBy(() -> transaction().executeWithoutResult(status ->
                completion.complete(claim, new StoredResponse(999, BODY, null))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(claims.claim(key, FINGERPRINT, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
    }

    private Claim claim() {
        return ((ClaimResult.Claimed) claims.claim(key, FINGERPRINT, new ClaimBudget())).claim();
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(manager);
    }
}
