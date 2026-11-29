package io.github.oct8hacker.ledger.idempotency;

import java.util.UUID;

public record Claim(byte[] keyHash, UUID ownerToken, RequestFingerprint fp) {
    public Claim {
        keyHash = keyHash.clone();
    }

    @Override
    public byte[] keyHash() {
        return keyHash.clone();
    }
}
