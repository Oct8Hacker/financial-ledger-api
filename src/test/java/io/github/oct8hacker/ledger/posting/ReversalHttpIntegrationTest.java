package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.security.AdminKey;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReversalHttpIntegrationTest {
    private static final String PATH = "/v1/transfers/{transferId}/reversals";

    @Autowired
    private KeyedPosting keyed;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Environment environment;
    @Autowired
    private PostingHooks hooks;
    @MockitoSpyBean
    private PostingService posting;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @AfterEach
    void resetHooks() {
        hooks.reset();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "wrong-key")
    void rejectsMissingOrWrongCredentialsBeforeCallingW3(String credential) throws Exception {
        var request = post(PATH, UUID.randomUUID());
        if (credential != null) {
            request.header(AdminKey.HEADER, credential);
        }

        mvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "ApiKey realm=\"ledger\""))
                .andExpect(jsonPath("$.type").value("/problems/admin-key-required"));
        verifyNoInteractions(posting);
    }

    @Test
    void reversesOnceAndRestoresBothBalances() throws Exception {
        var fixtures = new PostingFixtures(keyed, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.fundedWallet("INR", 50);
        var key = PostingFixtures.newKey();
        String reference = PostingFixtures.reference();
        assertThat(PostingFixtures.status(fixtures.transfer(key, source, destination, 125, reference))).isEqualTo(201);
        UUID original = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ?", UUID.class, reference);
        assertThat(fixtures.balance(source)).isEqualTo(375L);
        assertThat(fixtures.balance(destination)).isEqualTo(175L);
        long head = fixtures.headSequence();
        long claims = db.queryForObject("SELECT count(*) FROM idempotency_keys", Long.class);
        String admin = environment.getRequiredProperty("LEDGER_ADMIN_KEY");

        mvc.perform(post(PATH, original).header(AdminKey.HEADER, admin))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("reversal"))
                .andExpect(jsonPath("$.original_transfer_id").value(original.toString()))
                .andExpect(jsonPath("$.amount").value(125));

        UUID reversal = db.queryForObject("SELECT id FROM transactions WHERE original_transfer_id = ?",
                UUID.class, original);
        assertThat(reversal).isNotNull();
        mvc.perform(post(PATH, original).header(AdminKey.HEADER, admin))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/transfer-already-reversed"));

        assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE original_transfer_id = ?",
                Long.class, original)).isEqualTo(1L);
        assertThat(db.queryForList("""
                SELECT account_id FROM ledger_entries WHERE transaction_id = ? AND amount = 125 ORDER BY chain_seq
                """, UUID.class, reversal)).containsExactly(destination, source);
        assertThat(fixtures.balance(source)).isEqualTo(500L);
        assertThat(fixtures.balance(destination)).isEqualTo(50L);
        assertThat(fixtures.headSequence()).isEqualTo(head + 2);
        assertThat(db.queryForObject("SELECT count(*) FROM idempotency_keys", Long.class)).isEqualTo(claims);
    }

    @ParameterizedTest
    @CsvSource({
        "40001, 3, posting-unavailable, The reversal could not be completed.",
        "08006, 1, posting-outcome-unknown, The reversal may have completed. A retry can return 422"
                + " if the first reversal already committed."
    })
    void reportsCommitFailureWithoutIdempotencyKeyAdvice(String sqlState, int expectedAttempts,
            String problem, String detail) throws Exception {
        var fixtures = new PostingFixtures(keyed, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String reference = PostingFixtures.reference();
        var transfer = fixtures.transfer(PostingFixtures.newKey(), source, destination, 125, reference);
        assertThat(PostingFixtures.status(transfer)).isEqualTo(201);
        UUID original = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ?", UUID.class, reference);
        long head = fixtures.headSequence();
        var attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        hooks.setAfterBalanceUpdate(() -> TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new DataAccessResourceFailureException("Injected COMMIT failure",
                                new SQLException("Injected COMMIT failure", sqlState));
                    }
                }));

        mvc.perform(post(PATH, original).header(AdminKey.HEADER, environment.getRequiredProperty("LEDGER_ADMIN_KEY")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(problem.replace('-', '_')))
                .andExpect(jsonPath("$.type").value("/problems/" + problem))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").value(detail));

        assertThat(attempts).hasValue(expectedAttempts);
        assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE original_transfer_id = ?",
                Long.class, original)).isZero();
        assertThat(fixtures.headSequence()).isEqualTo(head);
        assertThat(fixtures.balance(source)).isEqualTo(375L);
        assertThat(fixtures.balance(destination)).isEqualTo(125L);
    }
}
