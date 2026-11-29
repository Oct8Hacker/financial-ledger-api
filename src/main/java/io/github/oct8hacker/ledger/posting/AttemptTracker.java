package io.github.oct8hacker.ledger.posting;

/**
 * Tells a known rollback from an unknown commit outcome (ADR-003 §4 steps 6 and 7). The posting transaction
 * marks its body finished as its last action. A subsequent failure leaves the COMMIT outcome unknown
 * unless PostgreSQL confirmed rollback.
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

    public boolean commitOutcomeUnknown(Throwable error) {
        return bodyFinished && !KeyedPosting.serverConfirmedRollback(error);
    }

    /** How many posting attempts ran: 1, unless a deadlock or serialization failure was retried. */
    public int attempts() {
        return attempts;
    }
}
