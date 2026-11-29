package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.IdempotencyService;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
    @Autowired
    private PostingHooks hooks;

    @MockitoSpyBean
    private IdempotencyService claims;
    @MockitoSpyBean
    private PostingService postingService;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @AfterEach
    void resetHooks() {
        hooks.reset();
    }

    @Test
    void rejectsInvalidJsonBeforeClaimingOrPosting() throws Exception {
        mvc.perform(deposit(UUID.randomUUID(), UUID.randomUUID().toString(), PostingFixtures.reference())
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("/problems/invalid-json"))
                .andExpect(jsonPath("$.code").value("invalid_json"));

        verifyNoInteractions(claims, postingService);
    }

    @Test
    void reportsAnUnknownDepositWallet() throws Exception {
        mvc.perform(deposit(UUID.randomUUID(), UUID.randomUUID().toString(), PostingFixtures.reference()))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("/problems/wallet-not-found"))
                .andExpect(jsonPath("$.code").value("wallet_not_found"));
    }

    @Test
    void rejectsRepeatedIdempotencyKeyBeforeClaimingOrPosting() throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(deposit(UUID.randomUUID(), key, PostingFixtures.reference()).header("Idempotency-Key", key))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("idempotency_key_malformed"));

        verifyNoInteractions(claims, postingService);
    }

    @Test
    void commitsOneDepositAndReplaysItsExactHttpBytes() throws Exception {
        UUID wallet = new PostingFixtures(posting, db).newWallet("INR");
        String key = UUID.randomUUID().toString();
        String reference = UUID.randomUUID().toString();
        long beforeHead = db.queryForObject("SELECT last_seq FROM chain_head WHERE id = 1", Long.class);
        var request = post("/v1/wallets/{walletId}/deposits", wallet)
                .header("Idempotency-Key", "\"" + key + "\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":125,\"reference_id\":\"" + reference + "\"}");

        byte[] original = mvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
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
        mvc.perform(deposit(wallet, key, reference))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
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
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(problem.replace('-', '_')))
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
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(problem.replace('-', '_')))
                .andExpect(jsonPath("$.type").value("/problems/" + problem))
                .andExpect(jsonPath("$.status").value(expectedStatus));
        verifyNoInteractions(postingService);
    }

    @Test
    void exhaustedServerConfirmedCommitRollbacksReturn503AndReleaseOnce() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID wallet = fixtures.newWallet("INR");
        UUID funding = fixtures.fundingAccount("INR");
        long head = fixtures.headSequence();
        long fundingBalance = fixtures.balance(funding);
        String key = UUID.randomUUID().toString();
        String reference = "w7-confirmed-rollback";
        var attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        PostingTestDatabase.ownerExecute("""
                CREATE FUNCTION w7_fail_deposit_commit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'Test serialization failure at commit' USING ERRCODE = '40001';
                END;
                $$;
                CREATE CONSTRAINT TRIGGER w7_fail_deposit_commit
                AFTER INSERT ON transactions DEFERRABLE INITIALLY DEFERRED
                FOR EACH ROW WHEN (NEW.reference_id = 'w7-confirmed-rollback')
                EXECUTE FUNCTION w7_fail_deposit_commit()
                """);
        try {
            mvc.perform(deposit(wallet, key, reference))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("posting_unavailable"))
                    .andExpect(jsonPath("$.type").value("/problems/posting-unavailable"));

            assertThat(attempts).hasValue(3);
            verify(claims).release(any());
            assertThat(fixtures.claimRows(IdempotencyKey.parse(key))).isZero();
            assertThat(fixtures.transactionsWithReference(reference)).isZero();
            assertThat(fixtures.headSequence()).isEqualTo(head);
            assertThat(fixtures.balance(wallet)).isZero();
            assertThat(fixtures.balance(funding)).isEqualTo(fundingBalance);
            assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ?",
                    Long.class, wallet)).isZero();
        } finally {
            PostingTestDatabase.ownerExecute("""
                    DROP TRIGGER w7_fail_deposit_commit ON transactions;
                    DROP FUNCTION w7_fail_deposit_commit()
                    """);
        }
    }

    @Test
    void missingFundingAccountCompletesTheClaimAndReplaysItsExact404Bytes() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID wallet = fixtures.newWallet("USD");
        UUID funding = fixtures.fundingAccount("USD");
        long head = fixtures.headSequence();
        long fundingBalance = fixtures.balance(funding);
        String key = UUID.randomUUID().toString();
        String reference = UUID.randomUUID().toString();
        var attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        PostingTestDatabase.ownerExecute("DELETE FROM funding_accounts WHERE currency = 'USD'");
        try {
            byte[] original = mvc.perform(deposit(wallet, key, reference))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                    .andExpect(jsonPath("$.code").value("posting_account_not_found"))
                    .andExpect(jsonPath("$.type").value("/problems/posting-account-not-found"))
                    .andReturn().getResponse().getContentAsByteArray();

            assertThat(db.queryForObject("""
                    SELECT status = 'completed' AND response_status = 404 AND completed_at IS NOT NULL
                    FROM idempotency_keys WHERE key_hash = ?
                    """, Boolean.class, IdempotencyKey.parse(key).hash())).isTrue();

            mvc.perform(deposit(wallet, key, reference))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                    .andExpect(content().bytes(original));

            assertThat(attempts).hasValue(1);
            assertThat(fixtures.transactionsWithReference(reference)).isZero();
            assertThat(fixtures.headSequence()).isEqualTo(head);
            assertThat(fixtures.balance(wallet)).isZero();
            assertThat(fixtures.balance(funding)).isEqualTo(fundingBalance);
            assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ?",
                    Long.class, wallet)).isZero();
        } finally {
            PostingTestDatabase.ownerExecute("INSERT INTO funding_accounts (account_id, currency) VALUES ('"
                    + funding + "', 'USD')");
        }
    }

    private static MockHttpServletRequestBuilder deposit(UUID wallet, String key, String reference) {
        return post("/v1/wallets/{walletId}/deposits", wallet)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":125,\"reference_id\":\"" + reference + "\"}");
    }
}
