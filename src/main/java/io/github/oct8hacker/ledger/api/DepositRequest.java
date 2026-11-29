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
import java.util.UUID;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * Validated deposit input, before any claim or wallet lookup.
 *
 * <p>The JSON Pointer prefix {@code /path} identifies path parameters in the same logical request
 * representation as {@code /headers}.
 */
public record DepositRequest(UUID walletId, IdempotencyKey key, int amount, String referenceId) {
    public static DepositRequest parse(String walletId, String key, String contentType, InputStream input)
            throws IOException {
        IdempotencyKey parsedKey = IdempotencyKeyHeader.parse(key);
        if (!UUID_TEXT.matcher(walletId).matches()) {
            String detail = "The walletId path parameter must be a UUID.";
            throw problem(HttpStatus.BAD_REQUEST, "invalid-wallet-id", "Invalid wallet ID",
                    detail, List.of(Map.of("pointer", "/path/walletId", "detail", detail)));
        }
        JsonNode object = MoneyMovementBody.read(contentType, input);
        List<Map<String, String>> errors = new ArrayList<>();
        int amount = MoneyMovementBody.amount(object, errors);
        String referenceId = MoneyMovementBody.referenceId(object, errors);
        object.propertyNames().stream()
                .filter(name -> !name.equals("amount") && !name.equals("reference_id"))
                .forEach(name -> errors.add(field(name, "Unknown field.")));
        if (!errors.isEmpty()) {
            throw problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-request-fields", "Invalid request fields",
                    "One or more deposit fields are invalid.", errors);
        }
        return new DepositRequest(UUID.fromString(walletId), parsedKey, amount, referenceId);
    }

    public RequestFingerprint fingerprint() {
        return RequestFingerprint.fromValidatedRequest("POST", "/v1/wallets/" + walletId + "/deposits",
                Map.of("amount", amount, "reference_id", referenceId));
    }
}
