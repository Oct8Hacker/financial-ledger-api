package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class PostingResponseRenderer {
    private static final DateTimeFormatter UTC_MICROS = new DateTimeFormatterBuilder().appendInstant(6).toFormatter();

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
                .put("created_at", UTC_MICROS.format(transaction.createdAt()))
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
        return storedProblem(rejection("/problems/reference-id-reused", "Reference ID reused",
                "This reference_id was already used with a different request payload."));
    }

    /** Renders a transfer between wallets of different currencies (FR-2.6). */
    public StoredResponse currencyMismatch() {
        ProblemDetail problem = rejection("/problems/currency-mismatch", "Currency mismatch",
                "The source and destination wallets must use the same currency.");
        problem.setProperty("code", "currency_mismatch");
        return storedProblem(problem);
    }

    /** Renders a transfer that would take the source wallet below zero (FR-2.7). */
    public StoredResponse insufficientFunds() {
        return storedProblem(rejection("/problems/insufficient-funds", "Insufficient funds",
                "The source wallet has insufficient funds for this transfer."));
    }

    /** Renders a missing account rejection decided inside posting (ADR-003 §4.5). */
    public StoredResponse postingAccountNotFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "An account required for this posting could not be found.");
        problem.setType(URI.create("/problems/posting-account-not-found"));
        problem.setTitle("Posting account not found");
        return storedProblem(problem);
    }

    private static ProblemDetail rejection(String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        return problem;
    }

    private StoredResponse storedProblem(ProblemDetail problem) {
        return new StoredResponse(problem.getStatus(), json.writeValueAsBytes(problem), null);
    }
}
