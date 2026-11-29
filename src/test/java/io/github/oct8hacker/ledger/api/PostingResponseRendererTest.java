package io.github.oct8hacker.ledger.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.api.PostingResponseRenderer.CreditEntry;
import io.github.oct8hacker.ledger.api.PostingResponseRenderer.Success;
import io.github.oct8hacker.ledger.api.PostingResponseRenderer.TransactionValues;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(PostingResponseRendererTest.ResponseController.class)
@Import({PostingResponseRenderer.class, PostingResponseRendererTest.ResponseController.class})
class PostingResponseRendererTest {
    private static final String PATH = "/test/reference-id-reused";
    private static final String REJECTION_PATH = "/test/rejection/{reason}";
    private static final String SUCCESS_PATH = "/test/posting/{type}/{outcome}";
    private static final UUID TRANSACTION_ID = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
    private static final UUID DEBIT_ACCOUNT = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
    private static final UUID CREDIT_ACCOUNT = UUID.fromString("550e8400-e29b-41d4-a716-446655440002");
    private static final String EXPECTED_CREATED_AT = "2026-11-29T04:23:05.123000Z";
    private static final TransactionValues TRANSACTION =
            new TransactionValues(TRANSACTION_ID, "Order_01", Instant.parse("2026-11-29T04:23:05.123Z"), "INR");
    private static final CreditEntry CREDIT = new CreditEntry(CREDIT_ACCOUNT, 3_000_000_000L);

    @Autowired
    private PostingResponseRenderer renderer;

    @Autowired
    private JsonMapper json;

    @Autowired
    private MockMvc mvc;

    @Test
    void rendersTheStoredRejection() {
        StoredResponse response = renderer.referenceIdReused();
        JsonNode body = json.readTree(new String(response.body(), StandardCharsets.UTF_8));

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.location()).isNull();
        assertThat(body.path("type").asText()).isEqualTo("/problems/reference-id-reused");
        assertThat(body.path("title").asText()).isEqualTo("Reference ID reused");
        assertThat(body.path("status").intValue()).isEqualTo(422);
        assertThat(body.path("detail").asText())
                .isEqualTo("This reference_id was already used with a different request payload.");
    }

    @Test
    void writesTheRenderedRejectionThroughTheHttpAdapter() throws Exception {
        byte[] storedBody = renderer.referenceIdReused().body();
        mvc.perform(get(PATH))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().bytes(storedBody))
                .andExpect(jsonPath("$.type").value("/problems/reference-id-reused"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest
    @CsvSource({
        "deposit, CREATED, 201",
        "deposit, REFERENCE_REPLAY, 200",
        "transfer, CREATED, 201",
        "transfer, REFERENCE_REPLAY, 200"
    })
    void rendersAndWritesPostingSuccess(String type, Success outcome, int expectedStatus) throws Exception {
        boolean transfer = type.equals("transfer");
        StoredResponse response = renderSuccess(renderer, type, outcome);
        String location = transfer && expectedStatus == 201 ? "/v1/transfers/" + TRANSACTION_ID : null;
        assertThat(response.status()).isEqualTo(expectedStatus);
        assertThat(response.location()).isEqualTo(location);

        JsonNode body = json.readTree(response.body());
        assertThat(body.path("id").asText()).isEqualTo(TRANSACTION_ID.toString());
        assertThat(body.path("type").asText()).isEqualTo(type);
        assertThat(body.path("reference_id").asText()).isEqualTo("Order_01");
        assertThat(body.path("created_at").asText()).isEqualTo(EXPECTED_CREATED_AT);
        assertThat(body.path("currency").asText()).isEqualTo("INR");
        assertThat(body.path("amount").isIntegralNumber()).isTrue();
        assertThat(body.path("amount").longValue()).isEqualTo(3_000_000_000L);
        if (transfer) {
            assertThat(body.size()).isEqualTo(8);
            assertThat(body.path("source_wallet_id").asText()).isEqualTo(DEBIT_ACCOUNT.toString());
            assertThat(body.path("destination_wallet_id").asText()).isEqualTo(CREDIT_ACCOUNT.toString());
        } else {
            assertThat(body.size()).isEqualTo(7);
            assertThat(body.path("wallet_id").asText()).isEqualTo(CREDIT_ACCOUNT.toString());
        }

        ResultMatcher locationHeader = location == null
                ? header().doesNotExist(HttpHeaders.LOCATION)
                : header().string(HttpHeaders.LOCATION, location);
        mvc.perform(get(SUCCESS_PATH, type, outcome.name()))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().bytes(response.body()))
                .andExpect(jsonPath("$.created_at").value(EXPECTED_CREATED_AT))
                .andExpect(locationHeader);
    }

    @ParameterizedTest
    @CsvSource({
        "currency-mismatch, Currency mismatch, The source and destination wallets must use the same currency.",
        "insufficient-funds, Insufficient funds, The source wallet has insufficient funds for this transfer."
    })
    void rendersAndWritesTransferRejection(String reason, String title, String detail) throws Exception {
        StoredResponse response = renderRejection(renderer, reason);
        assertThat(response.status()).isEqualTo(422);
        assertThat(response.location()).isNull();
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("type").asText()).isEqualTo("/problems/" + reason);
        assertThat(body.path("title").asText()).isEqualTo(title);
        assertThat(body.path("status").intValue()).isEqualTo(422);
        assertThat(body.path("detail").asText()).isEqualTo(detail);
        if (reason.equals("currency-mismatch")) {
            assertThat(body.path("code").asText()).isEqualTo("currency_mismatch");
        } else {
            assertThat(body.has("code")).isFalse();
        }

        mvc.perform(get(REJECTION_PATH, reason))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().bytes(response.body()))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    void rendersAndWritesMissingPostingAccount() throws Exception {
        StoredResponse response = renderer.postingAccountNotFound();
        assertThat(response.status()).isEqualTo(404);
        assertThat(response.location()).isNull();

        mvc.perform(get(REJECTION_PATH, "posting-account-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().bytes(response.body()))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.type").value("/problems/posting-account-not-found"))
                .andExpect(jsonPath("$.title").value("Posting account not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("An account required for this posting could not be found."))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    private static StoredResponse renderRejection(PostingResponseRenderer renderer, String reason) {
        return switch (reason) {
            case "currency-mismatch" -> renderer.currencyMismatch();
            case "insufficient-funds" -> renderer.insufficientFunds();
            case "posting-account-not-found" -> renderer.postingAccountNotFound();
            default -> throw new IllegalArgumentException(reason);
        };
    }

    private static StoredResponse renderSuccess(PostingResponseRenderer renderer, String type, Success outcome) {
        return type.equals("deposit") ? renderer.deposit(outcome, TRANSACTION, CREDIT)
                : renderer.transfer(outcome, TRANSACTION, DEBIT_ACCOUNT, CREDIT);
    }

    @RestController
    static class ResponseController {
        private final PostingResponseRenderer renderer;

        ResponseController(PostingResponseRenderer renderer) {
            this.renderer = renderer;
        }

        @GetMapping(PATH)
        ResponseEntity<byte[]> referenceIdReused() {
            return StoredResponseHttpAdapter.toResponseEntity(renderer.referenceIdReused());
        }

        @GetMapping(REJECTION_PATH)
        ResponseEntity<byte[]> rejection(@PathVariable String reason) {
            return StoredResponseHttpAdapter.toResponseEntity(renderRejection(renderer, reason));
        }

        @GetMapping(SUCCESS_PATH)
        ResponseEntity<byte[]> success(@PathVariable String type, @PathVariable Success outcome) {
            return StoredResponseHttpAdapter.toResponseEntity(renderSuccess(renderer, type, outcome));
        }
    }
}
