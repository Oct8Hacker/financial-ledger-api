package io.github.oct8hacker.ledger.idempotency;

public final class ClaimLostException extends RuntimeException {
    public ClaimLostException() {
        super("Idempotency claim is no longer owned and in progress");
    }
}
