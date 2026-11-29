package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.idempotency.Claim;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

/**
 * The outer posting bean (ADR-001, ADR-002 §4). It is deliberately not {@code @Transactional}: each retry
 * calls {@link PostingTransaction} again, so every attempt is a fresh transaction. Only SQLState
 * {@code 40P01} and {@code 40001} are retried, 3 attempts in total, then the last error propagates (503).
 * There are no {@code includes} or {@code excludes}, because Spring applies those before the predicate.
 */
@Service
public class PostingService {

    private final PostingTransaction transaction;

    PostingService(PostingTransaction transaction) {
        this.transaction = transaction;
    }

    @Retryable(predicate = SqlStateRetryPredicate.class, maxRetries = 2, delay = 20, jitter = 10, multiplier = 2)
    public StoredResponse post(PostingCommand command, Claim claim, AttemptTracker attempt) {
        return transaction.post(command, claim, attempt);
    }

    /** An admin reversal (FR-4.3): no Idempotency-Key, no claim, no stored response. */
    @Retryable(predicate = SqlStateRetryPredicate.class, maxRetries = 2, delay = 20, jitter = 10, multiplier = 2)
    public StoredResponse reverse(ReversalCommand command, AttemptTracker attempt) {
        return transaction.reverse(command, attempt);
    }
}
