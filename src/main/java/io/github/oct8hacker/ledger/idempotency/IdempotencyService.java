package io.github.oct8hacker.ledger.idempotency;

import java.util.Arrays;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class IdempotencyService {
    private static final Logger LOG = LoggerFactory.getLogger(IdempotencyService.class);
    private static final int MAX_INSERT_ATTEMPTS = 3;
    private static final int MAX_TAKEOVER_ATTEMPTS = 3;

    private final JdbcIdempotencyRepository repository;
    private final TransactionTemplate transaction;

    IdempotencyService(JdbcIdempotencyRepository repository, PlatformTransactionManager manager) {
        this.repository = repository;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public ClaimResult claim(IdempotencyKey key, RequestFingerprint fingerprint) {
        var candidate = new Claim(key.hash(), UUID.randomUUID(), fingerprint);
        return transaction.execute(status -> claim(candidate));
    }

    public void release(Claim claim) {
        try {
            if (!Boolean.TRUE.equals(transaction.execute(status -> repository.deleteInProgress(claim)))) {
                LOG.info("No owned in-progress idempotency claim to release");
            }
        } catch (RuntimeException ex) {
            // Database errors can include row values. Keep the log message independent of the exception.
            LOG.warn("Idempotency claim release transaction failed");
        }
    }

    private ClaimResult claim(Claim candidate) {
        int insertAttempts = 1;
        int takeoverAttempts = 0;
        if (repository.insert(candidate)) {
            return new ClaimResult.Claimed(candidate);
        }

        while (true) {
            var existing = repository.find(candidate.keyHash());
            if (existing.isEmpty()) {
                if (insertAttempts == MAX_INSERT_ATTEMPTS) {
                    return new ClaimResult.Unavailable();
                }
                insertAttempts++;
                if (repository.insert(candidate)) {
                    return new ClaimResult.Claimed(candidate);
                }
                continue;
            }

            var row = existing.orElseThrow();
            boolean sameFingerprint = Arrays.equals(row.fingerprint(), candidate.fp().hash());
            if (row.response() != null) {
                return sameFingerprint ? new ClaimResult.Replay(row.response()) : new ClaimResult.PayloadMismatch();
            }
            if (!row.expired() || !sameFingerprint) {
                return new ClaimResult.InProgress();
            }
            if (takeoverAttempts == MAX_TAKEOVER_ATTEMPTS) {
                return new ClaimResult.Unavailable();
            }
            takeoverAttempts++;
            if (repository.takeOver(candidate)) {
                return new ClaimResult.Claimed(candidate);
            }
        }
    }
}
