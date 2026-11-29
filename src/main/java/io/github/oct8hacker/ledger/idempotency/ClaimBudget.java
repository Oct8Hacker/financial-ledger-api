package io.github.oct8hacker.ledger.idempotency;

/** One budget for the initial claim and all sequential recovery calls in a request. */
public final class ClaimBudget {
    private int insertsRemaining = 3;
    private int takeoversRemaining = 3;

    boolean tryInsert() {
        if (insertsRemaining == 0) {
            return false;
        }
        insertsRemaining--;
        return true;
    }

    boolean tryTakeover() {
        if (takeoversRemaining == 0) {
            return false;
        }
        takeoversRemaining--;
        return true;
    }
}
