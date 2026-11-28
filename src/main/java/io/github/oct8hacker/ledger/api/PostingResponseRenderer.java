package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class PostingResponseRenderer {
    private final JsonMapper json;

    public PostingResponseRenderer(JsonMapper json) {
        this.json = json;
    }

    public StoredResponse deposit(Success outcome, TransactionValues transaction, CreditEntry credit) {
        ObjectNode body = successBody("deposit", transaction, credit)
                .put("wallet_id", credit.accountId().toString());
        return new StoredResponse(outcome.status, json.writeValueAsBytes(body), null);
    }

    public StoredResponse transfer(Success outcome, TransactionValues transaction, UUID debitAccountId,
            CreditEntry credit) {
        ObjectNode body = successBody("transfer", transaction, credit)
                .put("source_wallet_id", debitAccountId.toString())
                .put("destination_wallet_id", credit.accountId().toString());
        String location = outcome == Success.CREATED ? "/v1/transfers/" + transaction.id() : null;
        return new StoredResponse(outcome.status, json.writeValueAsBytes(body), location);
    }

    private ObjectNode successBody(String type, TransactionValues transaction, CreditEntry credit) {
        return json.createObjectNode()
                .put("id", transaction.id().toString())
                .put("type", type)
                .put("reference_id", transaction.referenceId())
                .put("created_at", transaction.createdAt().toString())
                .put("currency", transaction.currency())
                .put("amount", credit.amount());
    }

    public enum Success {
        CREATED(HttpStatus.CREATED),
        REFERENCE_REPLAY(HttpStatus.OK);

        private final int status;

        Success(HttpStatus status) {
            this.status = status.value();
        }
    }

    public record TransactionValues(UUID id, String referenceId, Instant createdAt, String currency) {}

    public record CreditEntry(UUID accountId, long amount) {}

    /** Renders a conflict with an existing reference_id for a different payload (FR-2.12). */
    public StoredResponse referenceIdReused() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                "This reference_id was already used with a different request payload.");
        problem.setType(URI.create("/problems/reference-id-reused"));
        problem.setTitle("Reference ID reused");
        return new StoredResponse(problem.getStatus(), json.writeValueAsBytes(problem), null);
    }
}
