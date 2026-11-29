package io.github.oct8hacker.ledger.posting;

import org.springframework.stereotype.Component;

/**
 * Test seams agreed in the posting-service interface (§6 decision 5): after the claim, inside the posting
 * transaction after the head lock, and after the balance update, plus one at the start of every attempt.
 * In production every hook is a no-op; tests in this package set them and reset them afterwards.
 */
@Component
public class PostingHooks {

    private static final Runnable NONE = () -> {
    };

    private volatile Runnable afterClaim = NONE;
    private volatile Runnable attemptStarted = NONE;
    private volatile Runnable afterHeadLock = NONE;
    private volatile Runnable afterBalanceUpdate = NONE;

    void afterClaim() {
        afterClaim.run();
    }

    void attemptStarted() {
        attemptStarted.run();
    }

    void afterHeadLock() {
        afterHeadLock.run();
    }

    void afterBalanceUpdate() {
        afterBalanceUpdate.run();
    }

    void setAfterClaim(Runnable hook) {
        afterClaim = hook;
    }

    void setAttemptStarted(Runnable hook) {
        attemptStarted = hook;
    }

    void setAfterHeadLock(Runnable hook) {
        afterHeadLock = hook;
    }

    void setAfterBalanceUpdate(Runnable hook) {
        afterBalanceUpdate = hook;
    }

    void reset() {
        afterClaim = NONE;
        attemptStarted = NONE;
        afterHeadLock = NONE;
        afterBalanceUpdate = NONE;
    }
}
