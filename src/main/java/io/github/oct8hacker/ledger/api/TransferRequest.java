package io.github.oct8hacker.ledger.api;

import static io.github.oct8hacker.ledger.api.MoneyMovementBody.UUID_TEXT;
import static io.github.oct8hacker.ledger.api.MoneyMovementBody.field;
import static io.github.oct8hacker.ledger.api.MoneyMovementBody.problem;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.RequestFingerprint;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/** Validated transfer input, before any claim or wallet lookup. */
public record TransferRequest(UUID sourceWalletId, UUID destinationWalletId, IdempotencyKey key,
                              int amount, String referenceId) {
    static final String PATH = "/v1/transfers";
    private static final String SOURCE = "source_wallet_id";
    private static final String DESTINATION = "destination_wallet_id";
    private static final Set<String> FIELDS = Set.of(SOURCE, DESTINATION, "amount", "reference_id");

    public static TransferRequest parse(String key, String contentType, InputStream input) throws IOException {
        IdempotencyKey parsedKey = IdempotencyKeyHeader.parse(key);
        JsonNode object = MoneyMovementBody.read(contentType, input);
        List<Map<String, String>> errors = new ArrayList<>();
        UUID source = walletId(object, SOURCE, errors);
        UUID destination = walletId(object, DESTINATION, errors);
        int amount = MoneyMovementBody.amount(object, errors);
        String referenceId = MoneyMovementBody.referenceId(object, errors);
        object.propertyNames().stream()
                .filter(name -> !FIELDS.contains(name))
                .forEach(name -> errors.add(field(name, "Unknown field.")));
        if (!errors.isEmpty()) {
            throw problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-request-fields", "Invalid request fields",
                    "One or more transfer fields are invalid.", errors);
        }
        return new TransferRequest(source, destination, parsedKey, amount, referenceId);
    }

    public RequestFingerprint fingerprint() {
        return RequestFingerprint.fromValidatedRequest("POST", PATH,
                Map.of(SOURCE, sourceWalletId, DESTINATION, destinationWalletId,
                        "amount", amount, "reference_id", referenceId));
    }

    private static UUID walletId(JsonNode object, String name, List<Map<String, String>> errors) {
        JsonNode node = object.path(name);
        if (node.isMissingNode()) {
            errors.add(field(name, "Wallet ID is required."));
            return null;
        }
        if (!node.isTextual() || !UUID_TEXT.matcher(node.asText()).matches()) {
            String detail = "Wallet ID must be a UUID string.";
            throw problem(HttpStatus.BAD_REQUEST, "invalid-wallet-id", "Invalid wallet ID",
                    detail, List.of(field(name, detail)));
        }
        return UUID.fromString(node.asText());
    }
}
