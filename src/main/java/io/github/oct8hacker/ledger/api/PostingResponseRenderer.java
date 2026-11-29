package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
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

    /**
     * A transfer read back with {@code GET} (FR-2.14, FR-4.7): the same fields as its creation response, plus
     * {@code reversal_id} once a reversal exists. Never stored, so it has no Location.
     */
    public StoredResponse transferRead(TransactionValues transaction, UUID debitAccountId, CreditEntry credit,
            UUID reversalId) {
        ObjectNode body = successBody("transfer", transaction, credit)
                .put("source_wallet_id", debitAccountId.toString())
                .put("destination_wallet_id", credit.accountId().toString());
        if (reversalId != null) {
            body.put("reversal_id", reversalId.toString());
        }
        return new StoredResponse(HttpStatus.OK.value(), json.writeValueAsBytes(body), null);
    }

    /** Provisional response for an admin reversal (FR-4.3). */
    public StoredResponse reversal(TransactionValues transaction, UUID originalTransferId, long amount) {
        ObjectNode body = json.createObjectNode()
                .put("id", transaction.id().toString())
                .put("type", "reversal")
                .put("original_transfer_id", originalTransferId.toString())
                .put("created_at", UTC_MICROS.format(transaction.createdAt()))
                .put("currency", transaction.currency())
                .put("amount", amount);
        return new StoredResponse(HttpStatus.CREATED.value(), json.writeValueAsBytes(body), null);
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
        return storedProblem(rejection("reference-id-reused", "Reference ID reused",
                "This reference_id was already used with a different request payload."));
    }

    /** Renders a transfer between wallets of different currencies (FR-2.6). */
    public StoredResponse currencyMismatch() {
        return storedProblem(rejection("currency-mismatch", "Currency mismatch",
                "The source and destination wallets must use the same currency."));
    }

    /** Renders a debit that would take the wallet below zero (FR-2.7, FR-4.6). */
    public StoredResponse insufficientFunds() {
        return storedProblem(rejection("insufficient-funds", "Insufficient funds",
                "The wallet to be debited has insufficient funds."));
    }

    public StoredResponse sameWallet() {
        return storedProblem(rejection("same-wallet", "Same wallet",
                "The source and destination wallets must be different."));
    }

    public StoredResponse transferNotFound() {
        return storedProblem(PostingProblem.body(HttpStatus.NOT_FOUND, "transfer-not-found", "Transfer not found",
                "No transfer exists with that ID."));
    }

    public StoredResponse transferAlreadyReversed() {
        return storedProblem(rejection("transfer-already-reversed", "Transfer already reversed",
                "The transfer has already been reversed."));
    }

    public StoredResponse transactionNotReversible() {
        return storedProblem(rejection("transaction-not-reversible", "Transaction not reversible",
                "Only a transfer can be reversed."));
    }

    public StoredResponse walletNotFound() {
        return storedProblem(PostingProblem.body(HttpStatus.NOT_FOUND, "wallet-not-found", "Wallet not found",
                "No wallet has this ID."));
    }

    /** Renders a missing account rejection decided inside posting (ADR-003 §4.5). */
    public StoredResponse postingAccountNotFound() {
        return storedProblem(PostingProblem.body(HttpStatus.NOT_FOUND, "posting-account-not-found",
                "Posting account not found", "An account required for this posting could not be found."));
    }

    private static ProblemDetail rejection(String type, String title, String detail) {
        return PostingProblem.body(HttpStatus.UNPROCESSABLE_CONTENT, type, title, detail);
    }

    private StoredResponse storedProblem(ProblemDetail problem) {
        return new StoredResponse(problem.getStatus(), json.writeValueAsBytes(problem), null);
    }
}
