package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransferHttpIntegrationTest {
    @Autowired
    private KeyedPosting posting;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @Test
    void postsOnceAcrossSameKeyAndNewKeyReferenceReplays() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String referenceId = PostingFixtures.reference();
        UUID key = UUID.randomUUID();
        String payload = """
                {"source_wallet_id":"%s","destination_wallet_id":"%s","amount":125,"reference_id":"%s"}
                """.formatted(source, destination, referenceId);
        long head = fixtures.headSequence();

        var response = mvc.perform(transfer(key, payload))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.type").value("transfer"))
                .andExpect(jsonPath("$.source_wallet_id").value(source.toString()))
                .andExpect(jsonPath("$.destination_wallet_id").value(destination.toString()))
                .andExpect(jsonPath("$.amount").value(125))
                .andExpect(jsonPath("$.reference_id").value(referenceId))
                .andReturn().getResponse();
        UUID transferId = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ? AND type = 'transfer'",
                UUID.class, referenceId);
        assertThat(transferId).isNotNull();
        String location = "/v1/transfers/" + transferId;
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo(location);
        byte[] original = response.getContentAsByteArray();

        mvc.perform(transfer(key, payload))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.LOCATION, location))
                .andExpect(content().bytes(original));
        mvc.perform(transfer(UUID.randomUUID(), payload))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().bytes(original));

        assertThat(fixtures.transactionsWithReference(referenceId)).isEqualTo(1);
        assertThat(db.queryForList("""
                SELECT direction FROM ledger_entries WHERE transaction_id = ? AND amount = 125 ORDER BY chain_seq
                """, String.class, transferId)).containsExactly("D", "C");
        assertThat(fixtures.headSequence()).isEqualTo(head + 2);
        assertThat(fixtures.balance(source)).isEqualTo(375L);
        assertThat(fixtures.balance(destination)).isEqualTo(125L);
    }

    private static MockHttpServletRequestBuilder transfer(UUID key, String payload) {
        return post("/v1/transfers").header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }
}
