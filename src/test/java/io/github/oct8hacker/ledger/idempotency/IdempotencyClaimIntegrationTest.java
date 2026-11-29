package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class IdempotencyClaimIntegrationTest {
    private static final String RESPONSE = "{\"label\":\"café\"}\n";
    private static final String LOCATION = "/v1/transfers/example";
    private static final RequestFingerprint FIRST = fingerprint(100);
    private static final RequestFingerprint DIFFERENT = fingerprint(200);

    @Autowired
    private IdempotencyService service;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;

    private final IdempotencyKey key = IdempotencyKey.parse(UUID.randomUUID().toString());

    @AfterEach
    void cleanUp() {
        deleteClaim();
    }

    @Test
    void insertsAndCommitsAnIndependentReadCommittedClaim() {
        var outer = new TransactionTemplate(manager);
        outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var repo = spy(new JdbcIdempotencyRepository(db));
        doAnswer(call -> {
            assertThat(db.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("read committed");
            return call.callRealMethod();
        }).when(repo).insert(any(Claim.class));

        Claim claim = outer.execute(status -> {
            var result = new IdempotencyService(repo, manager).claim(key, FIRST, new ClaimBudget());
            status.setRollbackOnly();
            return ((ClaimResult.Claimed) result).claim();
        });

        assertThat(claim.keyHash()).containsExactly(key.hash());
        assertThat(claim.fp()).isEqualTo(FIRST);
        assertThat(owner()).isEqualTo(claim.ownerToken());
        assertThat(db.queryForObject("""
                SELECT status = 'in_progress' AND fingerprint = ?
                       AND locked_until = created_at + interval '30 seconds'
                FROM idempotency_keys WHERE key_hash = ?
                """, Boolean.class, FIRST.hash(), key.hash())).isTrue();
    }

    @Tag("FR-2.4")
    @Tag("FR-2.5")
    @Tag("TQ-4")
    @Test
    void completedClaimReplaysExactBytesOrRejectsAMismatch() {
        seed(false);
        complete();
        assertReplay(service.claim(key, FIRST, new ClaimBudget()));
        assertThat(service.claim(key, DIFFERENT, new ClaimBudget())).isInstanceOf(ClaimResult.PayloadMismatch.class);
    }

    @Tag("FR-2.8")
    @Tag("TQ-4")
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void inProgressReturnsConflictWithoutChangingTheRow(boolean expired) {
        seed(expired);
        var before = db.queryForMap("SELECT * FROM idempotency_keys WHERE key_hash = ?", key.hash());
        assertThat(service.claim(key, DIFFERENT, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
        if (!expired) {
            assertThat(service.claim(key, FIRST, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
        }
        assertThat(db.queryForMap("SELECT * FROM idempotency_keys WHERE key_hash = ?", key.hash()))
                .usingRecursiveComparison().isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void equalityWithSqlNowCountsAsLive(boolean sameFingerprint) {
        seed(true);
        UUID originalOwner = owner();
        var repo = spy(new JdbcIdempotencyRepository(db));
        doAnswer(call -> {
            db.update("UPDATE idempotency_keys SET locked_until = now() WHERE key_hash = ?", key.hash());
            return call.callRealMethod();
        }).when(repo).find(any(byte[].class));

        var claims = new IdempotencyService(repo, manager);
        assertThat(claims.claim(key, sameFingerprint ? FIRST : DIFFERENT, new ClaimBudget()))
                .isInstanceOf(ClaimResult.InProgress.class);
        verify(repo, times(0)).takeOver(any(Claim.class));
        assertThat(owner()).isEqualTo(originalOwner);
    }

    @Test
    void matchingExpiredClaimRenewsTheLeaseAndChangesOnlyOwnership() {
        seed(true);
        UUID originalOwner = owner();
        var createdAt = db.queryForMap("SELECT created_at FROM idempotency_keys WHERE key_hash = ?", key.hash());
        var result = (ClaimResult.Claimed) service.claim(key, FIRST, new ClaimBudget());

        assertThat(result.claim().ownerToken()).isNotEqualTo(originalOwner).isEqualTo(owner());
        assertThat(db.queryForMap("SELECT created_at FROM idempotency_keys WHERE key_hash = ?", key.hash()))
                .isEqualTo(createdAt);
        assertThat(service.claim(key, FIRST, new ClaimBudget())).isInstanceOf(ClaimResult.InProgress.class);
    }

    @Test
    void twoMatchingTakeoversProduceOneOwnerAndOneConflict() throws Exception {
        seed(true);
        var repo = spy(new JdbcIdempotencyRepository(db));
        var bothReadTheExpiredRow = new CyclicBarrier(2);
        doAnswer(call -> {
            bothReadTheExpiredRow.await(5, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(repo).takeOver(any(Claim.class));
        var claimService = new IdempotencyService(repo, manager);

        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> claimService.claim(key, FIRST, new ClaimBudget()));
            var second = workers.submit(() -> claimService.claim(key, FIRST, new ClaimBudget()));
            ClaimResult firstResult = first.get(10, TimeUnit.SECONDS);
            ClaimResult secondResult = second.get(10, TimeUnit.SECONDS);
            ClaimResult winner = firstResult instanceof ClaimResult.Claimed ? firstResult : secondResult;
            ClaimResult loser = winner == firstResult ? secondResult : firstResult;

            assertThat(winner).isInstanceOfSatisfying(ClaimResult.Claimed.class,
                    claimed -> assertThat(claimed.claim().ownerToken()).isEqualTo(owner()));
            assertThat(loser).isInstanceOf(ClaimResult.InProgress.class);
        }
    }

    enum AfterLastMiss { ELIGIBLE, LIVE, COMPLETED, VANISHED, EXPIRED_MISMATCH }

    @ParameterizedTest
    @EnumSource(AfterLastMiss.class)
    void thirdTakeoverMissStillHonorsTheFinalReread(AfterLastMiss finalState) {
        seed(true);
        var repo = spy(new JdbcIdempotencyRepository(db));
        var attempts = new AtomicInteger();
        doAnswer(call -> {
            // Commit a competing owner's renewal between the read and the real guarded UPDATE.
            concurrently(() -> db.update("""
                    UPDATE idempotency_keys SET owner_token = ?, locked_until = now() + interval '30 seconds'
                    WHERE key_hash = ?
                    """, UUID.randomUUID(), key.hash()));
            assertThat((Boolean) call.callRealMethod()).isFalse();
            int attempt = attempts.incrementAndGet();
            concurrently(() -> {
                if (attempt < 3 || finalState == AfterLastMiss.ELIGIBLE) {
                    expireClaim();
                    return;
                }
                switch (finalState) {
                    case LIVE -> { }
                    case COMPLETED -> complete();
                    case VANISHED -> deleteClaim();
                    case EXPIRED_MISMATCH -> db.update("""
                            UPDATE idempotency_keys
                            SET fingerprint = ?, locked_until = now() - interval '1 day' WHERE key_hash = ?
                            """, DIFFERENT.hash(), key.hash());
                    default -> throw new AssertionError(finalState);
                }
            });
            return false;
        }).when(repo).takeOver(any(Claim.class));

        ClaimResult result = new IdempotencyService(repo, manager).claim(key, FIRST, new ClaimBudget());

        switch (finalState) {
            case ELIGIBLE -> assertThat(result).isInstanceOf(ClaimResult.Unavailable.class);
            case LIVE, EXPIRED_MISMATCH -> assertThat(result).isInstanceOf(ClaimResult.InProgress.class);
            case COMPLETED -> assertReplay(result);
            case VANISHED -> assertThat(result).isInstanceOf(ClaimResult.Claimed.class);
            default -> throw new AssertionError(finalState);
        }
        verify(repo, times(3)).takeOver(any(Claim.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void vanishedRowsEitherReclaimOrExhaustTheInsertBudget(boolean keepVanishing) {
        seed(false);
        var repo = spy(new JdbcIdempotencyRepository(db));
        doAnswer(call -> {
            boolean inserted = (Boolean) call.callRealMethod();
            if (!inserted) {
                concurrently(this::deleteClaim);
            }
            return inserted;
        }).when(repo).insert(any(Claim.class));
        if (keepVanishing) {
            doAnswer(call -> {
                var row = call.callRealMethod();
                concurrently(() -> seed(false));
                return row;
            }).when(repo).find(any(byte[].class));
        }

        ClaimResult result = new IdempotencyService(repo, manager).claim(key, FIRST, new ClaimBudget());

        assertThat(result).isInstanceOf(keepVanishing ? ClaimResult.Unavailable.class : ClaimResult.Claimed.class);
        verify(repo, times(keepVanishing ? 3 : 2)).insert(any(Claim.class));
    }

    @Test
    void insertBudgetCarriesAcrossCallsAndExhaustionStillReadsTheRow() {
        var repo = spy(new JdbcIdempotencyRepository(db));
        var claims = new IdempotencyService(repo, manager);
        var budget = new ClaimBudget();

        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(claims.claim(key, FIRST, budget)).isInstanceOf(ClaimResult.Claimed.class);
            deleteClaim();
        }
        assertThat(claims.claim(key, FIRST, budget)).isInstanceOf(ClaimResult.Unavailable.class);

        seed(false);
        assertThat(claims.claim(key, FIRST, budget)).isInstanceOf(ClaimResult.InProgress.class);
        complete();
        assertReplay(claims.claim(key, FIRST, budget));
        assertThat(claims.claim(key, DIFFERENT, budget)).isInstanceOf(ClaimResult.PayloadMismatch.class);
        verify(repo, times(3)).insert(any(Claim.class));
    }

    @Test
    void takeoverBudgetCarriesAcrossCallsIndependentlyOfInsertBudget() {
        var repo = spy(new JdbcIdempotencyRepository(db));
        var claims = new IdempotencyService(repo, manager);
        var budget = new ClaimBudget();
        seed(true);

        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(claims.claim(key, FIRST, budget)).isInstanceOf(ClaimResult.Claimed.class);
            expireClaim();
        }
        assertThat(claims.claim(key, FIRST, budget)).isInstanceOf(ClaimResult.Unavailable.class);
        assertThat(claims.claim(key, DIFFERENT, budget)).isInstanceOf(ClaimResult.InProgress.class);
        complete();
        assertReplay(claims.claim(key, FIRST, budget));
        assertThat(claims.claim(key, DIFFERENT, budget)).isInstanceOf(ClaimResult.PayloadMismatch.class);
        verify(repo, times(3)).takeOver(any(Claim.class));
        verify(repo, times(3)).insert(any(Claim.class));
    }

    private void concurrently(Runnable change) {
        var transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.executeWithoutResult(status -> change.run());
    }

    private void seed(boolean expired) {
        db.update("""
                INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until)
                VALUES (?, ?, 'in_progress', ?, now() + CAST(? AS interval))
                """, key.hash(), FIRST.hash(), UUID.randomUUID(), expired ? "-1 day" : "1 day");
    }

    private void expireClaim() {
        db.update("UPDATE idempotency_keys SET locked_until = now() - interval '1 day' WHERE key_hash = ?", key.hash());
    }

    private void complete() {
        db.update("""
                UPDATE idempotency_keys SET status = 'completed', completed_at = now(),
                    response_status = 201, response_body = ?, response_location = ? WHERE key_hash = ?
                """, RESPONSE, LOCATION, key.hash());
    }

    private void deleteClaim() {
        db.update("DELETE FROM idempotency_keys WHERE key_hash = ?", key.hash());
    }

    private UUID owner() {
        return db.queryForObject("SELECT owner_token FROM idempotency_keys WHERE key_hash = ?", UUID.class, key.hash());
    }

    private static void assertReplay(ClaimResult result) {
        assertThat(result).isInstanceOfSatisfying(ClaimResult.Replay.class, replay -> {
            assertThat(replay.response().status()).isEqualTo(201);
            assertThat(replay.response().body()).containsExactly(RESPONSE.getBytes(StandardCharsets.UTF_8));
            assertThat(replay.response().location()).isEqualTo(LOCATION);
        });
    }

    private static RequestFingerprint fingerprint(long amount) {
        return RequestFingerprint.fromValidatedRequest("POST", "/v1/transfers", Map.of("amount", amount));
    }
}
