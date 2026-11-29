package io.github.oct8hacker.ledger.posting;

import static io.github.oct8hacker.ledger.posting.PostingFixtures.newKey;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.reference;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@ActiveProfiles("test")
class PostingOutcomeRendererIntegrationTest {
    @Autowired
    private KeyedPosting keyed;
    @Autowired
    private PostingService posting;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private JsonMapper json;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @Test
    void rendersTransferAndReversalThroughTheRegisteredRenderer() {
        var fixtures = new PostingFixtures(keyed, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String referenceId = reference();

        var created = response(fixtures.transfer(newKey(), source, destination, 125, referenceId));
        JsonNode transfer = json.readTree(created.body());
        UUID transferId = UUID.fromString(transfer.path("id").asText());
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.location()).isEqualTo("/v1/transfers/" + transferId);
        assertThat(transfer.path("type").asText()).isEqualTo("transfer");
        assertThat(transfer.path("source_wallet_id").asText()).isEqualTo(source.toString());
        assertThat(transfer.path("destination_wallet_id").asText()).isEqualTo(destination.toString());
        assertThat(transfer.path("amount").longValue()).isEqualTo(125L);

        var replay = response(fixtures.transfer(newKey(), source, destination, 125, referenceId));
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.location()).isNull();
        assertThat(replay.body()).containsExactly(created.body());

        var reversed = reverse(transferId);
        JsonNode reversal = json.readTree(reversed.body());
        UUID reversalId = UUID.fromString(reversal.path("id").asText());
        assertThat(reversed.status()).isEqualTo(201);
        assertThat(reversed.location()).isNull();
        assertThat(reversal.size()).isEqualTo(6);
        assertThat(reversal.path("type").asText()).isEqualTo("reversal");
        assertThat(reversal.path("original_transfer_id").asText()).isEqualTo(transferId.toString());
        assertThat(reversal.path("created_at").asText()).matches(".*\\.\\d{6}Z");
        assertThat(reversal.path("currency").asText()).isEqualTo("INR");
        assertThat(reversal.path("amount").isIntegralNumber()).isTrue();
        assertThat(reversal.path("amount").longValue()).isEqualTo(125L);
        assertThat(db.queryForObject("SELECT original_transfer_id FROM transactions WHERE id = ?",
                UUID.class, reversalId)).isEqualTo(transferId);
        assertThat(fixtures.balance(source)).isEqualTo(500L);
        assertThat(fixtures.balance(destination)).isZero();

        assertProblem(reverse(transferId), 422, "transfer-already-reversed");
        assertProblem(reverse(reversalId), 422, "transaction-not-reversible");
        assertProblem(reverse(UUID.randomUUID()), 404, "transfer-not-found");
        assertProblem(response(fixtures.transfer(newKey(), source, source, 125, reference())),
                422, "same-wallet");
    }

    private StoredResponse reverse(UUID transferId) {
        return posting.reverse(new ReversalCommand(transferId), new AttemptTracker());
    }

    private void assertProblem(StoredResponse response, int status, String type) {
        assertThat(response.status()).isEqualTo(status);
        assertThat(response.location()).isNull();
        assertThat(json.readTree(response.body()).path("type").asText()).isEqualTo("/problems/" + type);
    }
}
