package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Reading transfers back: by ID with the reversal link, by reference_id, and no mutation methods. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransferReadHttpIntegrationTest {
    @Autowired
    private KeyedPosting keyed;
    @Autowired
    private PostingService posting;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JsonMapper json;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @Test
    @Tag("FR-2")
    void theLocationOfANewTransferReturnsTheSameTransfer() throws Exception {
        Created created = newTransfer(125);

        JsonNode read = body(mvc.perform(get(created.location()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION)));

        assertThat(read).isEqualTo(created.body());
        assertThat(read.has("reversal_id")).isFalse();
    }

    @Test
    @Tag("FR-4.7")
    void aReversedTransferLinksToItsReversalAndIsOtherwiseUnchanged() throws Exception {
        Created created = newTransfer(125);
        UUID reversal = reverse(created.id());

        JsonNode read = body(mvc.perform(get(created.location())).andExpect(status().isOk()));

        assertThat(read.path("reversal_id").asText()).isEqualTo(reversal.toString());
        ObjectNode withoutLink = ((ObjectNode) read.deepCopy());
        withoutLink.remove("reversal_id");
        assertThat(withoutLink).isEqualTo(created.body());
    }

    @Test
    @Tag("FR-2.14")
    void looksATransferUpByItsReferenceId() throws Exception {
        Created created = newTransfer(125);
        String reference = created.body().path("reference_id").asText();

        JsonNode byReference = body(mvc.perform(get("/v1/transfers").queryParam("reference_id", reference))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")));
        assertThat(byReference).isEqualTo(created.body());

        UUID reversal = reverse(created.id());
        JsonNode afterReversal = body(mvc.perform(get("/v1/transfers").queryParam("reference_id", reference))
                .andExpect(status().isOk()));
        assertThat(afterReversal.path("reversal_id").asText()).isEqualTo(reversal.toString());
    }

    @Test
    @Tag("IF-6")
    void aMalformedTransferIdIs400() throws Exception {
        problem(mvc.perform(get("/v1/transfers/not-a-uuid")), 400, "malformed-transfer-id")
                .andExpect(jsonPath("$.errors[0].pointer").value("/path/transferId"));
    }

    @Test
    @Tag("IF-6")
    void anUnknownTransferIdIs404() throws Exception {
        problem(mvc.perform(get("/v1/transfers/" + UUID.randomUUID())), 404, "transfer-not-found");
    }

    @Test
    @Tag("FR-2.14")
    void anUnknownReferenceIs404() throws Exception {
        problem(mvc.perform(get("/v1/transfers").queryParam("reference_id", PostingFixtures.reference())), 404,
                "transfer-not-found");
    }

    @Test
    @Tag("FR-4.5")
    void depositsAndReversalsAreNotTransfers() throws Exception {
        var fixtures = new PostingFixtures(keyed, db);
        String depositReference = PostingFixtures.reference();
        UUID wallet = fixtures.newWallet("INR");
        assertThat(PostingFixtures.status(fixtures.deposit(PostingFixtures.newKey(), wallet, 500, depositReference)))
                .isEqualTo(201);
        UUID deposit = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ?", UUID.class,
                depositReference);
        UUID reversal = reverse(newTransfer(125).id());

        problem(mvc.perform(get("/v1/transfers/" + deposit)), 404, "transfer-not-found");
        problem(mvc.perform(get("/v1/transfers/" + reversal)), 404, "transfer-not-found");
        problem(mvc.perform(get("/v1/transfers").queryParam("reference_id", depositReference)), 404,
                "transfer-not-found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "dot.not.allowed",
        "x1234567890123456789012345678901234567890123456789012345678901234"})
    @Tag("FR-2.11")
    void aMalformedReferenceIs400(String reference) throws Exception {
        problem(mvc.perform(get("/v1/transfers").queryParam("reference_id", reference)), 400,
                "invalid-reference-id")
                .andExpect(jsonPath("$.errors[0].pointer").value("/query/reference_id"));
    }

    @Test
    @Tag("FR-2.14")
    void theReferenceLookupNeedsExactlyOneReference() throws Exception {
        problem(mvc.perform(get("/v1/transfers")), 400, "invalid-reference-id");
        problem(mvc.perform(get("/v1/transfers").queryParam("reference_id", "a", "b")), 400,
                "invalid-reference-id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE"})
    @Tag("FR-4.2")
    @Tag("IF-10")
    void transfersAndLedgerEntriesCannotBeChangedOrDeleted(String method) throws Exception {
        Created created = newTransfer(125);
        UUID wallet = UUID.fromString(created.body().path("source_wallet_id").asText());
        String[][] routes = {
            {"/v1/transfers", "GET", "POST"},
            {created.location(), "GET"},
            {created.location() + "/reversals", "POST"},
            {"/v1/wallets/" + wallet + "/transactions", "GET"}
        };
        for (String[] route : routes) {
            String allow = problem(mvc.perform(request(HttpMethod.valueOf(method), route[0])), 405,
                    "method-not-allowed")
                    .andExpect(jsonPath("$.status").value(405))
                    .andExpect(jsonPath("$.title").value("Method not allowed"))
                    .andExpect(jsonPath("$.detail").value("This route does not support " + method + "."))
                    .andReturn().getResponse().getHeader(HttpHeaders.ALLOW);
            assertThat(allow).as("Allow on %s", route[0]).isNotNull();
            List<String> allowed = Arrays.stream(allow.split(",")).map(String::trim).toList();
            assertThat(allowed).as("Allow on %s", route[0]).contains(Arrays.copyOfRange(route, 1, route.length))
                    .doesNotContain("PUT", "PATCH", "DELETE");
        }
    }

    private record Created(UUID id, String location, JsonNode body) {}

    /** A transfer created over HTTP, as a client would, with its 201 body and Location. */
    private Created newTransfer(long amount) throws Exception {
        var fixtures = new PostingFixtures(keyed, db);
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        String payload = json.writeValueAsString(json.createObjectNode()
                .put("source_wallet_id", source.toString())
                .put("destination_wallet_id", destination.toString())
                .put("amount", amount)
                .put("reference_id", PostingFixtures.reference()));
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/v1/transfers").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        JsonNode body = json.readTree(response.getContentAsByteArray());
        return new Created(UUID.fromString(body.path("id").asText()), response.getHeader(HttpHeaders.LOCATION), body);
    }

    private UUID reverse(UUID transfer) {
        var response = posting.reverse(new ReversalCommand(transfer), new AttemptTracker());
        assertThat(response.status()).isEqualTo(201);
        return UUID.fromString(json.readTree(response.body()).path("id").asText());
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static ResultActions problem(ResultActions result, int status, String type) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("/problems/" + type))
                .andExpect(jsonPath("$.code").value(type.replace('-', '_')));
    }
}
