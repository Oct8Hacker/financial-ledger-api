package io.github.oct8hacker.ledger.api;

import java.net.URI;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponseException;

/** HTTP responses for posting failures outside the posting transaction. */
public final class PostingProblemDetails {
    private static final Set<String> TEMPORARY_SQL_STATES = Set.of("40P01", "40001", "55P03", "57014");

    private PostingProblemDetails() {
    }

    public static ErrorResponseException postingUnavailable() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "/problems/posting-unavailable", "Posting unavailable",
                "The posting could not be completed. Retry later with the same Idempotency-Key.");
    }

    public static ErrorResponseException commitOutcomeUnknown() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "/problems/posting-outcome-unknown", "Posting outcome unknown",
                "The posting may have completed. Retry with the same Idempotency-Key to recover the result.");
    }

    public static ErrorResponseException postingFailed() {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "/problems/posting-failed", "Posting failed",
                "The posting could not be completed.");
    }

    static ErrorResponseException reversalUnavailable() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "/problems/posting-unavailable", "Posting unavailable",
                "The reversal could not be completed.");
    }

    static ErrorResponseException reversalOutcomeUnknown() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "/problems/posting-outcome-unknown", "Posting outcome unknown",
                "The reversal may have completed.");
    }

    static boolean temporaryFailure(Throwable error) {
        boolean openingTransaction = false;
        for (Throwable cause = error; cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException) {
                openingTransaction = true;
            }
            if (openingTransaction && cause instanceof SQLTransientConnectionException) {
                return true;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && TEMPORARY_SQL_STATES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        return new ErrorResponseException(status, problem, null);
    }
}
