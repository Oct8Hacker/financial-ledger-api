package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
class IdempotencyReleaseIntegrationTest {
    private static final RequestFingerprint FINGERPRINT =
            RequestFingerprint.fromValidatedRequest("POST", "/v1/transfers", Map.of("amount", 100L));

    @Autowired
    private IdempotencyService service;
    @Autowired
    private IdempotencyCompletion completion;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;
    @Autowired
    private Environment environment;

    private final IdempotencyKey key = IdempotencyKey.parse(UUID.randomUUID().toString());

    @AfterEach
    void deleteFixture() {
        db.update("DELETE FROM idempotency_keys WHERE key_hash = ?", key.hash());
    }

    @Test
    void applicationRoleReleasesCurrentClaimIndependentlyOfCaller() {
        assertThat(db.queryForObject("SELECT current_user", String.class))
                .isEqualTo(environment.getRequiredProperty("spring.datasource.username"));
        assertThat(db.queryForObject("""
                SELECT current_user <> pg_get_userbyid(relowner)
                FROM pg_class WHERE oid = 'idempotency_keys'::regclass
                """, Boolean.class)).isTrue();
        Claim current = claim();

        new TransactionTemplate(manager).executeWithoutResult(status -> {
            service.release(current);
            status.setRollbackOnly();
        });

        assertThat(db.queryForObject("SELECT count(*) FROM idempotency_keys WHERE key_hash = ?",
                Long.class, key.hash())).isZero();
        assertThat(claim().ownerToken()).isNotEqualTo(current.ownerToken());
    }

    @Test
    void staleOwnerCannotReleaseReplacementClaim() {
        Claim stale = claim();
        db.update("UPDATE idempotency_keys SET locked_until = now() - interval '1 day' WHERE key_hash = ?",
                key.hash());
        Claim replacement = claim();
        assertThat(replacement.ownerToken()).isNotEqualTo(stale.ownerToken());

        service.release(stale);

        assertThat(db.queryForObject("SELECT owner_token FROM idempotency_keys WHERE key_hash = ?",
                UUID.class, key.hash())).isEqualTo(replacement.ownerToken());
        assertThat(service.claim(key, FINGERPRINT, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
    }

    @Test
    void ownerCannotReleaseCompletedClaim() {
        Claim current = claim();
        new TransactionTemplate(manager).executeWithoutResult(status ->
                completion.complete(current, new StoredResponse(201, new byte[] {'{', '}'}, null)));

        service.release(current);

        assertThat(service.claim(key, FINGERPRINT, new ClaimBudget())).isInstanceOfSatisfying(ClaimResult.Replay.class,
                replay -> assertThat(replay.response().status()).isEqualTo(201));
    }

    @Test
    void databaseFailureRollsBackTheDeleteAndDoesNotEscape() {
        Claim current = claim();
        var repository = spy(new JdbcIdempotencyRepository(db));
        doAnswer(call -> {
            assertThat((Boolean) call.callRealMethod()).isTrue();
            // Fail on the same JDBC connection after the real guarded delete.
            db.queryForObject("SELECT 1 / 0", Integer.class);
            return true;
        }).when(repository).deleteInProgress(current);
        var failingService = new IdempotencyService(repository, manager);

        assertThatCode(() -> failingService.release(current)).doesNotThrowAnyException();

        assertThat(db.queryForObject("SELECT owner_token FROM idempotency_keys WHERE key_hash = ?",
                UUID.class, key.hash())).isEqualTo(current.ownerToken());
        assertThat(service.claim(key, FINGERPRINT, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
    }

    private Claim claim() {
        return ((ClaimResult.Claimed) service.claim(key, FINGERPRINT, new ClaimBudget())).claim();
    }
}
