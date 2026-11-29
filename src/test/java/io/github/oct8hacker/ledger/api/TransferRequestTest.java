package io.github.oct8hacker.ledger.api;

import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(TransferRequestTest.ValidationController.class)
@Import(TransferRequestTest.ValidationController.class)
class TransferRequestTest {
    private static final String FINGERPRINT = "84950a2991504f3667e6387ae7cd07f1915ddde9f1b57eb169b1b5790f5bf8ca";
    private static final String SOURCE = "550e8400-e29b-41d4-a716-446655440000";
    private static final String DESTINATION = "550e8400-e29b-41d4-a716-446655440001";
    private static final String BODY = """
            {"source_wallet_id":"%s","destination_wallet_id":"%s","amount":1,"reference_id":"ref"}
            """;

    @Autowired
    private MockMvc mvc;

    @Test
    void fingerprintsValidatedFieldsIndependentlyOfOrderAndUuidCase() throws Exception {
        mvc.perform(request(body())).andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value(FINGERPRINT));
        String reordered = """
                {"reference_id":"ref", "amount":1, "destination_wallet_id":"%s", "source_wallet_id":"%s"}
                """;
        mvc.perform(request(reordered.formatted(DESTINATION.toUpperCase(Locale.ROOT), SOURCE.toUpperCase(Locale.ROOT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value(FINGERPRINT));
    }

    @ParameterizedTest
    @ValueSource(strings = {SOURCE, DESTINATION})
    void fingerprintsEachWalletId(String walletId) throws Exception {
        String changed = body().replace(walletId, "550e8400-e29b-41d4-a716-446655440002");
        mvc.perform(request(changed)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").isNotEmpty())
                .andExpect(jsonPath("$.fingerprint").value(not(FINGERPRINT)));
    }

    @ParameterizedTest
    @CsvSource({
        "source_wallet_id, 5, 400, invalid-wallet-id",
        "destination_wallet_id, '\"1-1-1-1-1\"', 400, invalid-wallet-id",
        "amount, '\"1\"', 422, invalid-request-fields",
        "reference_id, 5, 400, invalid-request",
        "reference_id, '\"bad.ref\"', 422, invalid-request-fields"
    })
    void rejectsInvalidFields(String name, String value, int code, String type) throws Exception {
        String original = switch (name) {
            case "source_wallet_id" -> "\"" + SOURCE + "\"";
            case "destination_wallet_id" -> "\"" + DESTINATION + "\"";
            case "amount" -> "1";
            case "reference_id" -> "\"ref\"";
            default -> throw new AssertionError(name);
        };
        String prefix = "\"" + name + "\":";
        problem(request(body().replace(prefix + original, prefix + value)), code, type)
                .andExpect(jsonPath("$.errors[0].pointer").value("/" + name));
    }

    @Test
    void rejectsMissingWalletAndUnknownCurrency() throws Exception {
        String invalid = body().replace("\"source_wallet_id\":\"" + SOURCE + "\"", "\"currency\":\"USD\"");
        problem(request(invalid), 422, "invalid-request-fields")
                .andExpect(jsonPath("$.errors[0].pointer").value("/source_wallet_id"))
                .andExpect(jsonPath("$.errors[1].pointer").value("/currency"));
    }

    @Test
    void rejectsDuplicateMembers() throws Exception {
        problem(request(body().replace("\"amount\":1", "\"amount\":1,\"amount\":1")), 400, "invalid-json");
    }

    @Test
    void enforcesSizeAndMediaType() throws Exception {
        String valid = body();
        problem(request(valid + " ".repeat(16 * 1024 + 1 - valid.length())), 413, "request-body-too-large");
        problem(request(valid).contentType(MediaType.TEXT_PLAIN), 415, "unsupported-media-type");
    }

    @Test
    void requiresIdempotencyKey() throws Exception {
        problem(post(TransferRequest.PATH).contentType(MediaType.APPLICATION_JSON).content(body()),
                400, "idempotency-key-missing");
    }

    private static String body() {
        return BODY.formatted(SOURCE, DESTINATION);
    }

    private static MockHttpServletRequestBuilder request(String body) {
        return post(TransferRequest.PATH).header(IdempotencyKeyHeader.NAME, SOURCE)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions problem(MockHttpServletRequestBuilder request, int code, String type) throws Exception {
        return mvc.perform(request).andExpect(status().is(code))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(code))
                .andExpect(jsonPath("$.type").value("/problems/" + type));
    }

    @RestController
    static class ValidationController {
        @PostMapping(TransferRequest.PATH)
        Map<String, String> validate(HttpServletRequest request) throws IOException {
            TransferRequest transfer = TransferRequest.parse(request.getHeader(IdempotencyKeyHeader.NAME),
                    request.getContentType(), request.getInputStream());
            return Map.of("fingerprint", HexFormat.of().formatHex(transfer.fingerprint().hash()));
        }
    }
}
