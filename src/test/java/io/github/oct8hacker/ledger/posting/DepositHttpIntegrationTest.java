package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.IdempotencyService;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.CannotCreateTransactionException;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DepositHttpIntegrationTest {
    @Autowired
    private KeyedPosting posting;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private MockMvc mvc;

    @MockitoSpyBean
    private IdempotencyService claims;
    @MockitoSpyBean
    private PostingService postingService;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @Test
    void commitsOneDepositAndReplaysItsExactHttpBytes() throws Exception {
        UUID wallet = new PostingFixtures(posting, db).newWallet("INR");
        String key = UUID.randomUUID().toString();
        String reference = UUID.randomUUID().toString();
        long beforeHead = db.queryForObject("SELECT last_seq FROM chain_head WHERE id = 1", Long.class);
        var request = post("/v1/wallets/{walletId}/deposits", wallet)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":125,\"reference_id\":\"" + reference + "\"}");

        byte[] original = mvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.type").value("deposit"))
                .andExpect(jsonPath("$.wallet_id").value(wallet.toString()))
                .andExpect(jsonPath("$.reference_id").value(reference))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.amount").value(125))
                .andReturn().getResponse().getContentAsByteArray();

        UUID transaction = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ?",
                UUID.class, reference);
        assertThat(transaction).isNotNull();
        mvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().bytes(original));

        assertThat(db.queryForList("""
                SELECT direction FROM ledger_entries WHERE transaction_id = ? AND amount = 125 ORDER BY chain_seq
                """, String.class, transaction)).containsExactly("D", "C");
        assertThat(db.queryForObject("SELECT last_seq FROM chain_head WHERE id = 1", Long.class))
                .isEqualTo(beforeHead + 2);
        assertThat(db.queryForObject("SELECT stored_balance FROM accounts WHERE id = ?", Long.class, wallet))
                .isEqualTo(125L);
    }

    @ParameterizedTest
    @CsvSource({", idempotency-key-missing", "bad, idempotency-key-malformed"})
    void rejectsInvalidKeyBeforeClaimingOrPosting(String key, String problem) throws Exception {
        var request = post("/v1/wallets/{walletId}/deposits", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":125,\"reference_id\":\"invalid-key-test\"}");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }

        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/" + problem))
                .andExpect(jsonPath("$.errors[0].pointer").value("/headers/Idempotency-Key"));

        verifyNoInteractions(claims, postingService);
    }

    @ParameterizedTest
    @CsvSource({"true, 503, posting-unavailable", "false, 500, posting-failed"})
    void mapsTransactionOpenFailures(boolean transientFailure, int expectedStatus, String problem) throws Exception {
        SQLException cause = transientFailure ? new SQLTransientConnectionException("Pool acquisition timed out")
                : new SQLNonTransientConnectionException("Connection configuration failed");
        assertThat(cause.getSQLState()).isNull();
        doThrow(new CannotCreateTransactionException("Could not open JDBC Connection for transaction", cause))
                .when(claims).claim(any(), any(), any());

        mvc.perform(post("/v1/wallets/{walletId}/deposits", UUID.randomUUID())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":125,\"reference_id\":\"transaction-open-test\"}"))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/" + problem))
                .andExpect(jsonPath("$.status").value(expectedStatus));
        verifyNoInteractions(postingService);
    }
}
