package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.idempotency.Claim;
import io.github.oct8hacker.ledger.idempotency.ClaimBudget;
import io.github.oct8hacker.ledger.idempotency.ClaimLostException;
import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.IdempotencyService;
import io.github.oct8hacker.ledger.idempotency.RequestFingerprint;
import org.springframework.stereotype.Service;

/**
 * One keyed deposit or transfer from claim to response (ADR-003 §4, posting-service interface §1):
 * <ol>
 *   <li>claim the key in its own short transaction, with one {@link ClaimBudget} for the whole request;</li>
 *   <li>post through the outer retry bean;</li>
 *   <li>on {@link ClaimLostException}, nothing committed and the key belongs to someone else: claim again
 *       with the same budget, which answers replay, 409, 422 or 503, or a fresh claim to post with;</li>
 *   <li>on any other error after a known rollback, release the claim once, then rethrow (503 or 500);</li>
 *   <li>on an error during COMMIT: only an SQLState that means PostgreSQL rejected the transaction (a
 *       serialization failure, a deadlock or an integrity-constraint violation) proves it rolled back, so
 *       release the claim as above; every other outcome, including {@code 40003} and a lost connection, is
 *       unknown, so keep the claim and throw {@link CommitOutcomeUnknownException} (503).</li>
 * </ol>
 */
@Service
public class KeyedPosting {

    /** The SQLStates outside class 23 that prove the transaction rolled back. */
    private static final java.util.Set<String> ROLLED_BACK = java.util.Set.of("40001", "40P01", "40002");

    private final IdempotencyService claims;
    private final PostingService posting;
    private final PostingHooks hooks;

    KeyedPosting(IdempotencyService claims, PostingService posting, PostingHooks hooks) {
        this.claims = claims;
        this.posting = posting;
        this.hooks = hooks;
    }

    public PostingResult execute(IdempotencyKey key, RequestFingerprint fingerprint, PostingCommand command) {
        ClaimBudget budget = new ClaimBudget();
        while (true) {
            ClaimResult result = claims.claim(key, fingerprint, budget);
            if (!(result instanceof ClaimResult.Claimed claimed)) {
                return new PostingResult.NotClaimed(result);
            }
            Claim claim = claimed.claim();
            hooks.afterClaim();
            AttemptTracker attempt = new AttemptTracker();
            try {
                return new PostingResult.Responded(posting.post(command, claim, attempt));
            } catch (RuntimeException ex) {
                if (isClaimLost(ex)) {
                    // Rolled back and no longer ours: no release, same budget (ADR-003 §4 step 4).
                    continue;
                }
                if (attempt.commitOutcomeUnknown() && !serverConfirmedRollback(ex)) {
                    throw new CommitOutcomeUnknownException(ex);
                }
                claims.release(claim);
                throw ex;
            }
        }
    }

    /**
     * True only when the first SQLState in the cause chain proves PostgreSQL rejected the transaction, so it
     * rolled back: {@code 40001} (serialization failure), {@code 40P01} (deadlock), {@code 40002} (integrity
     * constraint at COMMIT) or any class {@code 23} integrity-constraint violation. Everything else, including
     * {@code 40003} (statement completion unknown), a connection exception (class {@code 08}), a shutdown
     * ({@code 57P*}), an unclassified SQLState or none at all, leaves the COMMIT outcome unknown (PR #55 review).
     */
    static boolean serverConfirmedRollback(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                return ROLLED_BACK.contains(state) || state.startsWith("23");
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }

    private static boolean isClaimLost(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ClaimLostException) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }
}
