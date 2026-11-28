package io.github.oct8hacker.ledger.idempotency;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class IdempotencyExpiryJob {
    private final JdbcIdempotencyRepository repository;

    IdempotencyExpiryJob(JdbcIdempotencyRepository repository) {
        this.repository = repository;
    }

    @Scheduled(cron = "0 0 * * * *", zone = "UTC")
    public void deleteExpired() {
        repository.deleteExpired();
    }
}
