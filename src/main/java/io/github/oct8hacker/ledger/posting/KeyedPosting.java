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
 *   <li>on an error during COMMIT: if PostgreSQL answered with an SQLState (for example {@code 40001}), the
 *       transaction definitely rolled back, so release the claim as above; only a lost connection or a missing
 *       answer leaves the outcome unknown, so keep the claim and throw {@link CommitOutcomeUnknownException}
 *       (503).</li>
 * </ol>
 */
@Service
public class KeyedPosting {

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
     * True when PostgreSQL itself reported the failure with an SQLState, so it rolled the transaction back.
     * A connection exception (class {@code 08}) or an operator or crash shutdown ({@code 57P01} to
     * {@code 57P03}) means the COMMIT acknowledgement may have been lost: the outcome is unknown.
     */
    static boolean serverConfirmedRollback(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                return !state.startsWith("08") && !state.startsWith("57P");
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
