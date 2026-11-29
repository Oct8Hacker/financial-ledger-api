package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/** Maps claim rejections to the Problem Details types in ADR-003 §8. */
public final class ClaimProblemDetails {
    private ClaimProblemDetails() {
    }

    public static ErrorResponseException toException(ClaimResult.InProgress result) {
        return problem(HttpStatus.CONFLICT, "idempotency-request-in-progress",
                "Idempotency request in progress", "This Idempotency-Key has an in-progress claim.");
    }

    public static ErrorResponseException toException(ClaimResult.PayloadMismatch result) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency-key-reused",
                "Idempotency key reused", "This Idempotency-Key was already used with a different request payload.");
    }

    public static ErrorResponseException toException(ClaimResult.Unavailable result) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "idempotency-claim-unavailable",
                "Idempotency claim unavailable",
                "The idempotency claim could not be acquired. Retry later with the same Idempotency-Key.");
    }

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        return PostingProblem.exception(PostingProblem.body(status, type, title, detail));
    }
}
