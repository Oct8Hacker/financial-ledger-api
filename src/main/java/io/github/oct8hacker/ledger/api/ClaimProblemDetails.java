package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Maps claim rejections to the Problem Details types in ADR-003 §8. */
public final class ClaimProblemDetails {
    private ClaimProblemDetails() {
    }

    public static ErrorResponseException toException(ClaimResult.InProgress result) {
        return problem(HttpStatus.CONFLICT, "/problems/idempotency-request-in-progress",
                "Idempotency request in progress", "This Idempotency-Key has an in-progress claim.");
    }

    public static ErrorResponseException toException(ClaimResult.PayloadMismatch result) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "/problems/idempotency-key-reused",
                "Idempotency key reused", "This Idempotency-Key was already used with a different request payload.");
    }

    public static ErrorResponseException toException(ClaimResult.Unavailable result) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "/problems/idempotency-claim-unavailable",
                "Idempotency claim unavailable",
                "The idempotency claim could not be acquired. Retry later with the same Idempotency-Key.");
    }

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        return new ErrorResponseException(status, problem, null);
    }
}
