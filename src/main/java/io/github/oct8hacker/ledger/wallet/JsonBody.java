package io.github.oct8hacker.ledger.wallet;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.ErrorResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Strict request-body reading for W2 (IF-4, IF-5): JSON objects only, no duplicate keys or trailing
 * content, at most 16 KB. Parser messages are never echoed, since they can contain the input (IF-11).
 */
final class JsonBody {

    static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
    private static final int BODY_LIMIT = 16 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private JsonBody() {
    }

    /** The body as a JSON object; an absent or empty body is an empty object. */
    static JsonNode readObject(String contentType, byte[] body) {
        if (body == null || body.length == 0) {
            return JSON.createObjectNode();
        }
        if (body.length > BODY_LIMIT) {
            throw ApiProblems.problem(HttpStatus.PAYLOAD_TOO_LARGE, "request-body-too-large",
                    "Request body too large", "The request body must be at most 16 KB.");
        }
        requireJson(contentType);
        try {
            JsonNode node = JSON.readTree(body);
            if (node != null && node.isObject()) {
                return node;
            }
        } catch (JacksonException ignored) {
            // Invalid JSON: answered below without the parser's message.
        }
        throw ApiProblems.problem(HttpStatus.BAD_REQUEST, "invalid-json", "Invalid JSON",
                "The request body must be a JSON object.");
    }

    /** IF-4: any field not in {@code allowed} is a 422 error. */
    static void rejectUnknownFields(JsonNode object, List<String> allowed, List<Map<String, String>> errors) {
        object.propertyNames().stream()
                .filter(name -> !allowed.contains(name))
                .forEach(name -> errors.add(ApiProblems.field("/" + name, "Unknown field.")));
    }

    /** IF-5: a present field of the wrong JSON type is a 400, not a 422. */
    static ErrorResponseException wrongType(String name, String expected) {
        String detail = "The " + name + " field must be " + expected + ".";
        return ApiProblems.problem(HttpStatus.BAD_REQUEST, "invalid-request", "Invalid request",
                "A request field has the wrong JSON type.", List.of(ApiProblems.field("/" + name, detail)));
    }

    private static void requireJson(String contentType) {
        if (contentType != null) {
            try {
                if (MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))) {
                    return;
                }
            } catch (InvalidMediaTypeException ignored) {
                // Same answer as an unsupported type.
            }
        }
        throw ApiProblems.problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type",
                "Unsupported media type", "The request Content-Type must be application/json.");
    }
}
