package io.github.oct8hacker.ledger.posting;

/**
 * The connection failed during COMMIT, so the posting may or may not have committed. The claim is kept:
 * a same-key retry replays the stored response if it committed, or takes over after the lease if it did
 * not. The API answers 503 (ADR-003 §4 step 7).
 */
public final class CommitOutcomeUnknownException extends RuntimeException {

    public CommitOutcomeUnknownException(Throwable cause) {
        super("The posting commit outcome is unknown", cause);
    }
}
