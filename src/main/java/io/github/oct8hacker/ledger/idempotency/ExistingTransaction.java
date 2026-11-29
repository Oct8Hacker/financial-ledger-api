package io.github.oct8hacker.ledger.idempotency;

import java.time.Instant;
import java.util.UUID;

public record ExistingTransaction(UUID id, String type, String currency, String referenceId,
                                  Instant createdAt, byte[] requestFingerprint) {
    public ExistingTransaction {
        requestFingerprint = requestFingerprint.clone();
    }

    @Override
    public byte[] requestFingerprint() {
        return requestFingerprint.clone();
    }
}
