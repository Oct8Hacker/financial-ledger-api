package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * HTTP validation for the Idempotency-Key header (FR-2.2, IF-7, IF-10).
 *
 * <p>The JSON Pointer {@code /headers/Idempotency-Key} identifies the header's expected
 * location in a logical request representation, even when the header is absent.
 */
public final class IdempotencyKeyHeader {
    public static final String NAME = "Idempotency-Key";

    private IdempotencyKeyHeader() {
    }

    /** Parses the raw header value, where null represents an absent header. */
    public static IdempotencyKey parse(String value) {
        if (value == null) {
            throw badRequest("/problems/idempotency-key-missing", "Missing Idempotency-Key",
                    "The Idempotency-Key header is required.");
        }

        try {
            return IdempotencyKey.parse(value);
        } catch (IllegalArgumentException ex) {
            throw badRequest("/problems/idempotency-key-malformed", "Malformed Idempotency-Key",
                    "The Idempotency-Key header must be a UUID.");
        }
    }

    private static ErrorResponseException badRequest(String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        problem.setProperty("errors", List.of(Map.of("pointer", "/headers/" + NAME, "detail", detail)));
        return new ErrorResponseException(HttpStatus.BAD_REQUEST, problem, null);
    }
}
