package io.github.oct8hacker.ledger.api;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** HTTP responses for deposit and transfer posting failures outside the posting transaction. */
public final class PostingProblemDetails {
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

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        return new ErrorResponseException(status, problem, null);
    }
}
