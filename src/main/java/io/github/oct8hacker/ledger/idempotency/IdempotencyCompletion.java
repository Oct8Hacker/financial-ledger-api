package io.github.oct8hacker.ledger.idempotency;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdempotencyCompletion {
    private final JdbcIdempotencyRepository repository;

    IdempotencyCompletion(JdbcIdempotencyRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(Claim claim, StoredResponse response) {
        if (!repository.complete(claim, response)) {
            throw new ClaimLostException();
        }
    }
}
