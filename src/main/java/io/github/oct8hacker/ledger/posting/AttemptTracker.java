package io.github.oct8hacker.ledger.posting;

/**
 * Tells a known rollback from an unknown commit outcome (ADR-003 §4 steps 6 and 7). The posting transaction
 * marks its body finished as its last action, so an exception after that came from COMMIT, whose outcome
 * the application cannot know: the claim must then be kept, not released.
 */
public final class AttemptTracker {

    private volatile boolean bodyFinished;
    private volatile int attempts;

    void started() {
        bodyFinished = false;
        attempts++;
    }

    void bodyFinished() {
        bodyFinished = true;
    }

    boolean commitOutcomeUnknown() {
        return bodyFinished;
    }

    /** How many posting attempts ran: 1, unless a deadlock or serialization failure was retried. */
    public int attempts() {
        return attempts;
    }
}
