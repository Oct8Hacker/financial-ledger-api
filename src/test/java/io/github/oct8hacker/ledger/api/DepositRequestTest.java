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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(DepositRequestTest.ValidationController.class)
@Import(DepositRequestTest.ValidationController.class)
class DepositRequestTest {
    private static final String PATH = "/v1/wallets/{walletId}/deposits";
    private static final String UUID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String BODY = "{\"amount\":100000000,\"reference_id\":\"Deposit_1-USD\"}";
    private static final String FINGERPRINT = "036a7dfa67ae7f0dd7e8060f4b9a0d43786867641b4a1b8065d12d1bd079f5c8";

    @Autowired
    private MockMvc mvc;

    @Test
    void acceptsValidDepositAtSizeAndAmountLimits() throws Exception {
        String padded = BODY + " ".repeat(16 * 1024 - BODY.length());
        mvc.perform(request(padded)).andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value(UUID))
                .andExpect(jsonPath("$.amount").value(100_000_000))
                .andExpect(jsonPath("$.referenceId").value("Deposit_1-USD"));
    }

    @Test
    void fingerprintsCanonicalRequest() throws Exception {
        mvc.perform(request(BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value(FINGERPRINT));
        mvc.perform(request(UUID.toUpperCase(Locale.ROOT), BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value(FINGERPRINT));
        mvc.perform(request("{ \"reference_id\" : \"Deposit_1-USD\", \"amount\" : 100000000 }\n"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value(FINGERPRINT));
    }

    @Test
    void changingWalletPathIdChangesFingerprint() throws Exception {
        mvc.perform(request("550e8400-e29b-41d4-a716-446655440001", BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").isNotEmpty())
                .andExpect(jsonPath("$.fingerprint").value(not(FINGERPRINT)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-100", "100000001", "100.5", "1e2", "\"100\"", "true", "null"})
    void rejectsInvalidAmounts(String amount) throws Exception {
        problem(request("{\"amount\":" + amount + ",\"reference_id\":\"ref\"}"), 422, "invalid-request-fields")
                .andExpect(jsonPath("$.errors[0].pointer").value("/amount"));
    }

    @Test
    void reportsMissingAndUnknownFieldsWithEscapedPointers() throws Exception {
        problem(request("{\"balance\":0,\"x~/y\":0,\"currency\":\"USD\"}"), 422, "invalid-request-fields")
                .andExpect(jsonPath("$.errors[*].pointer",
                        org.hamcrest.Matchers.containsInAnyOrder(
                                "/amount", "/reference_id", "/balance", "/x~0~1y", "/currency")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has spaces", "bad.ref",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void rejectsInvalidReferenceIds(String referenceId) throws Exception {
        problem(request("{\"amount\":1,\"reference_id\":\"" + referenceId + "\"}"), 422, "invalid-request-fields")
                .andExpect(jsonPath("$.errors[0].pointer").value("/reference_id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "null", "true", "[]"})
    void rejectsWrongReferenceType(String referenceId) throws Exception {
        problem(request("{\"amount\":1,\"reference_id\":" + referenceId + "}"), 400, "invalid-request")
                .andExpect(jsonPath("$.errors[0].pointer").value("/reference_id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{\"amount\":100", "[]", "{} {}"})
    void rejectsInvalidJsonBodies(String body) throws Exception {
        problem(request(body), 400, "invalid-json");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"amount\":100,\"amount\":100,\"reference_id\":\"ref\"}",
        "{\"amount\":100,\"reference_id\":\"first\",\"reference_id\":\"second\"}"
    })
    void rejectsDuplicateJsonMembers(String body) throws Exception {
        problem(request(body), 400, "invalid-json");
    }

    @Test
    void rejectsMalformedWalletId() throws Exception {
        problem(post(PATH, "1-1-1-1-1").header(IdempotencyKeyHeader.NAME, UUID)
                .contentType(MediaType.APPLICATION_JSON).content(BODY), 400, "invalid-wallet-id")
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/path/walletId"))
                .andExpect(jsonPath("$.errors[0].detail").value("The walletId path parameter must be a UUID."));
    }

    @Test
    void rejectsMissingAndMalformedKeys() throws Exception {
        problem(post(PATH, UUID).contentType(MediaType.APPLICATION_JSON).content(BODY),
                400, "idempotency-key-missing");
        problem(post(PATH, UUID).header(IdempotencyKeyHeader.NAME, "bad")
                .contentType(MediaType.APPLICATION_JSON).content(BODY), 400, "idempotency-key-malformed");
    }

    @Test
    void rejectsUnsupportedMediaType() throws Exception {
        problem(request(BODY).contentType(MediaType.TEXT_PLAIN), 415, "unsupported-media-type");
    }

    @Test
    void rejectsBodyAboveSizeLimit() throws Exception {
        problem(request(BODY + " ".repeat(16 * 1024 + 1 - BODY.length())), 413, "request-body-too-large");
    }

    private static MockHttpServletRequestBuilder request(String body) {
        return request(UUID, body);
    }

    private static MockHttpServletRequestBuilder request(String walletId, String body) {
        return post(PATH, walletId).header(IdempotencyKeyHeader.NAME, UUID)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions problem(MockHttpServletRequestBuilder request, int statusCode, String type)
            throws Exception {
        return mvc.perform(request).andExpect(status().is(statusCode))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(statusCode))
                .andExpect(jsonPath("$.type").value("/problems/" + type))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @RestController
    static class ValidationController {
        @PostMapping(PATH)
        Map<String, Object> deposit(@PathVariable String walletId, HttpServletRequest request) throws IOException {
            DepositRequest deposit = DepositRequest.parse(walletId, request.getHeader(IdempotencyKeyHeader.NAME),
                    request.getContentType(), request.getInputStream());
            return Map.of("walletId", deposit.walletId(), "amount", deposit.amount(),
                    "referenceId", deposit.referenceId(),
                    "fingerprint", HexFormat.of().formatHex(deposit.fingerprint().hash()));
        }
    }
}
