package io.github.oct8hacker.ledger.idempotency;

public sealed interface ClaimResult {
    record Claimed(Claim claim) implements ClaimResult {}

    record Replay(StoredResponse response) implements ClaimResult {}

    record InProgress() implements ClaimResult {}

    record PayloadMismatch() implements ClaimResult {}

    record Unavailable() implements ClaimResult {}
}
