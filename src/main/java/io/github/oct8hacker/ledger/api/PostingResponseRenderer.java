package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class PostingResponseRenderer {
    private final JsonMapper json;

    public PostingResponseRenderer(JsonMapper json) {
        this.json = json;
    }

    /** Renders a conflict with an existing reference_id for a different payload (FR-2.12). */
    public StoredResponse referenceIdReused() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                "This reference_id was already used with a different request payload.");
        problem.setType(URI.create("/problems/reference-id-reused"));
        problem.setTitle("Reference ID reused");
        return new StoredResponse(problem.getStatus(), json.writeValueAsBytes(problem), null);
    }
}
