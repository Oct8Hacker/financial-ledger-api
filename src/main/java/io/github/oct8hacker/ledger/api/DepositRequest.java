package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validated deposit input, before any claim or wallet lookup.
 *
 * <p>The JSON Pointer prefix {@code /path} identifies path parameters in the same logical request
 * representation as {@code /headers}.
 */
public record DepositRequest(UUID walletId, IdempotencyKey key, int amount, String referenceId) {
    private static final int BODY_LIMIT = 16 * 1024;
    private static final int MAX_AMOUNT = 100_000_000;
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
    private static final Pattern REFERENCE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    public static DepositRequest parse(String walletId, String key, String contentType, InputStream input)
            throws IOException {
        IdempotencyKey parsedKey = IdempotencyKeyHeader.parse(key);
        if (!UUID_TEXT.matcher(walletId).matches()) {
            String detail = "The walletId path parameter must be a UUID.";
            throw problem(HttpStatus.BAD_REQUEST, "invalid-wallet-id", "Invalid wallet ID",
                    detail, List.of(Map.of("pointer", "/path/walletId", "detail", detail)));
        }
        requireJson(contentType);
        byte[] body = input.readNBytes(BODY_LIMIT + 1);
        if (body.length > BODY_LIMIT) {
            throw problem(HttpStatus.PAYLOAD_TOO_LARGE, "request-body-too-large", "Request body too large",
                    "The request body must be at most 16 KB.", List.of());
        }

        JsonNode object = readObject(body);
        List<Map<String, String>> errors = new ArrayList<>();
        JsonNode amount = object.path("amount");
        if (!amount.isIntegralNumber() || !amount.canConvertToInt()
                || amount.intValue() < 1 || amount.intValue() > MAX_AMOUNT) {
            errors.add(field("amount", "Amount must be an integer from 1 to 100000000."));
        }

        JsonNode reference = object.path("reference_id");
        if (!reference.isMissingNode() && !reference.isTextual()) {
            throw problem(HttpStatus.BAD_REQUEST, "invalid-request", "Invalid request",
                    "A request field has the wrong JSON type.",
                    List.of(field("reference_id", "Reference ID must be a string.")));
        }
        if (reference.isMissingNode() || !REFERENCE_ID.matcher(reference.asText()).matches()) {
            errors.add(field("reference_id",
                    "Reference ID must contain 1 to 64 letters, digits, underscores or hyphens."));
        }
        object.propertyNames().stream()
                .filter(name -> !name.equals("amount") && !name.equals("reference_id"))
                .forEach(name -> errors.add(field(name, "Unknown field.")));
        if (!errors.isEmpty()) {
            throw problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-request-fields", "Invalid request fields",
                    "One or more deposit fields are invalid.", errors);
        }
        return new DepositRequest(UUID.fromString(walletId), parsedKey, amount.intValue(), reference.asText());
    }

    private static void requireJson(String contentType) {
        if (contentType != null) {
            try {
                if (MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))) {
                    return;
                }
            } catch (InvalidMediaTypeException ignored) {
                // Invalid and unsupported media types share the same response.
            }
        }
        throw problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type", "Unsupported media type",
                "The request Content-Type must be application/json.", List.of());
    }

    private static JsonNode readObject(byte[] body) {
        try {
            JsonNode node = JSON.readTree(body);
            if (node != null && node.isObject()) {
                return node;
            }
        } catch (JacksonException ignored) {
            // Parser messages can contain input and implementation details.
        }
        throw problem(HttpStatus.BAD_REQUEST, "invalid-json", "Invalid JSON",
                "The request body must be a JSON object.", List.of());
    }

    private static Map<String, String> field(String name, String detail) {
        return Map.of("pointer", "/" + name.replace("~", "~0").replace("/", "~1"), "detail", detail);
    }

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail,
            List<Map<String, String>> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("/problems/" + type));
        problem.setTitle(title);
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return new ErrorResponseException(status, problem, null);
    }
}
