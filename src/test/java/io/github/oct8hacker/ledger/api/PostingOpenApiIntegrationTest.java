package io.github.oct8hacker.ledger.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PostingOpenApiIntegrationTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JsonMapper json;

    @Test
    void documentsThePostingRoutesAndTheirDistinctHeadersAndResponses() throws Exception {
        byte[] body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode spec = json.readTree(body);
        JsonNode paths = spec.path("paths");
        JsonNode deposit = paths.path("/v1/wallets/{walletId}/deposits").path("post");
        JsonNode transfer = paths.path("/v1/transfers").path("post");
        JsonNode reversal = paths.path("/v1/transfers/{transferId}/reversals").path("post");

        assertKeyedOperation(deposit, "Deposit");
        assertKeyedOperation(transfer, "Transfer");
        assertThat(deposit.at("/responses/201/headers/Location").isMissingNode()).isTrue();
        assertThat(transfer.at("/responses/201/headers/Location/schema/type").asText()).isEqualTo("string");
        assertThat(transfer.at("/responses/200/headers/Location").isMissingNode()).isTrue();

        assertThat(reversal.at("/security/0/adminKey").isArray()).isTrue();
        assertThat(spec.at("/components/securitySchemes/adminKey/type").asText()).isEqualTo("apiKey");
        assertThat(spec.at("/components/securitySchemes/adminKey/in").asText()).isEqualTo("header");
        assertThat(spec.at("/components/securitySchemes/adminKey/name").asText()).isEqualTo("X-Admin-Key");
        assertThat(reversal.path("parameters")).noneSatisfy(parameter ->
                assertThat(parameter.path("name").asText()).isEqualTo("Idempotency-Key"));
        assertThat(reversal.has("requestBody")).isFalse();
        assertThat(reversal.at("/responses/201/headers/Location").isMissingNode()).isTrue();
        assertThat(reversal.at("/responses/201/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/ReversalResponse");
        assertThat(reversal.at("/responses/503/description").asText())
                .contains("A retry can return 422 if the first reversal already committed.");
        assertThat(reversal.at("/responses/401/headers/WWW-Authenticate").isObject()).isTrue();
        assertProblemResponses(reversal, "400", "401", "404", "422", "500", "503");

        JsonNode schemas = spec.at("/components/schemas");
        for (String name : new String[]{"DepositResponse", "TransferResponse", "ReversalResponse"}) {
            assertThat(schemas.path(name).at("/properties/created_at/description").asText())
                    .contains("exactly six fractional digits");
        }
        assertThat(schemas.at("/ReversalResponse/properties/original_transfer_id/format").asText()).isEqualTo("uuid");
        assertThat(schemas.at("/ReversalResponse/description").asText()).contains("Provisional");
        assertThat(schemas.at("/ProblemResponse/required")).anyMatch(field -> field.asText().equals("code"));
        assertThat(schemas.at("/TransferResponse/properties/reversal_id").isMissingNode()).isTrue();

        JsonNode byId = paths.path("/v1/transfers/{transferId}").path("get");
        JsonNode byReference = paths.path("/v1/transfers").path("get");
        for (JsonNode read : new JsonNode[]{byId, byReference}) {
            assertThat(read.at("/responses/200/content/application~1json/schema/$ref").asText())
                    .isEqualTo("#/components/schemas/TransferDetails");
            assertProblemResponses(read, "400", "404");
        }
        assertThat(byReference.path("parameters")).anySatisfy(parameter -> {
            assertThat(parameter.path("name").asText()).isEqualTo("reference_id");
            assertThat(parameter.path("in").asText()).isEqualTo("query");
            assertThat(parameter.path("required").asBoolean()).isTrue();
        });
        assertThat(schemas.at("/TransferDetails/properties/reversal_id/format").asText()).isEqualTo("uuid");
        assertThat(schemas.at("/TransferDetails/required")).noneMatch(field -> field.asText().equals("reversal_id"));
    }

    private static void assertKeyedOperation(JsonNode operation, String name) {
        assertThat(operation.path("parameters")).anySatisfy(parameter -> {
            assertThat(parameter.path("name").asText()).isEqualTo("Idempotency-Key");
            assertThat(parameter.path("in").asText()).isEqualTo("header");
            assertThat(parameter.path("required").asBoolean()).isTrue();
            assertThat(parameter.at("/schema/type").asText()).isEqualTo("string");
            assertThat(parameter.at("/schema/format").isMissingNode()).isTrue();
            assertThat(parameter.at("/examples/bare/value").asText())
                    .isEqualTo("550e8400-e29b-41d4-a716-446655440000");
            assertThat(parameter.at("/examples/quoted/value").asText())
                    .isEqualTo("\"550e8400-e29b-41d4-a716-446655440000\"");
            assertThat(parameter.path("description").asText())
                    .contains("Use a fresh v4 UUID for each new operation and the same key for retries.",
                            "stored status",
                            "Completed results become eligible for cleanup once more than 24 hours have "
                                    + "elapsed since the initial claim.");
        });
        assertThat(operation.at("/requestBody/required").asBoolean()).isTrue();
        assertThat(operation.at("/requestBody/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/" + name + "Input");
        for (String statusCode : new String[]{"200", "201"}) {
            assertThat(operation.at("/responses/" + statusCode + "/content/application~1json/schema/$ref").asText())
                    .isEqualTo("#/components/schemas/" + name + "Response");
        }
        assertProblemResponses(operation, "400", "404", "409", "413", "415", "422", "500", "503");
    }

    private static void assertProblemResponses(JsonNode operation, String... statusCodes) {
        for (String statusCode : statusCodes) {
            assertThat(operation.at("/responses/" + statusCode + "/content/application~1problem+json/schema/$ref")
                    .asText()).isEqualTo("#/components/schemas/ProblemResponse");
        }
    }
}
