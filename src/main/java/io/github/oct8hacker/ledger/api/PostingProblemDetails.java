package io.github.oct8hacker.ledger.api;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Transient HTTP failures for deposit and transfer posting. */
public final class PostingProblemDetails {
    private PostingProblemDetails() {
    }

    public static ErrorResponseException postingUnavailable() {
        return unavailable("/problems/posting-unavailable", "Posting unavailable",
                "The posting could not be completed. Retry later with the same Idempotency-Key.");
    }

    public static ErrorResponseException commitOutcomeUnknown() {
        return unavailable("/problems/posting-outcome-unknown", "Posting outcome unknown",
                "The posting may have completed. Retry with the same Idempotency-Key to recover the result.");
    }

    private static ErrorResponseException unavailable(String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        return new ErrorResponseException(HttpStatus.SERVICE_UNAVAILABLE, problem, null);
    }
}
