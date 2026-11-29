package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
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
    @Autowired
    private PostingHooks hooks;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @AfterEach
    void resetHooks() {
        hooks.reset();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsRepeatedIdempotencyKeysBeforeClaimingOrPosting(boolean identical) throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String reference = PostingFixtures.reference();
        UUID first = UUID.randomUUID();
        UUID second = identical ? first : UUID.randomUUID();
        long head = fixtures.headSequence();

        mvc.perform(transfer(first, payload(source, destination, 125, reference))
                        .header("Idempotency-Key", second.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("/problems/idempotency-key-malformed"))
                .andExpect(jsonPath("$.code").value("idempotency_key_malformed"));

        assertThat(fixtures.claimRows(IdempotencyKey.parse(first.toString()))).isZero();
        assertThat(fixtures.claimRows(IdempotencyKey.parse(second.toString()))).isZero();
        assertThat(fixtures.transactionsWithReference(reference)).isZero();
        assertThat(fixtures.headSequence()).isEqualTo(head);
    }

    @Test
    void reportsAnUnknownTransferWallet() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        String payload = payload(source, UUID.randomUUID(), 125, PostingFixtures.reference());

        mvc.perform(transfer(UUID.randomUUID(), payload))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.type").value("/problems/wallet-not-found"))
                .andExpect(jsonPath("$.code").value("wallet_not_found"));
    }

    @Test
    void postsOnceAcrossSameKeyAndNewKeyReferenceReplays() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String referenceId = PostingFixtures.reference();
        UUID key = UUID.randomUUID();
        String payload = payload(source, destination, 125, referenceId);
        long head = fixtures.headSequence();

        var response = mvc.perform(transfer(key, payload))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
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

        assertCreatedReplay(key, payload, response);
        mvc.perform(transfer(UUID.randomUUID(), payload))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().bytes(original));

        assertOneTransfer(referenceId, transferId);
        assertThat(fixtures.headSequence()).isEqualTo(head + 2);
        assertThat(fixtures.balance(source)).isEqualTo(375L);
        assertThat(fixtures.balance(destination)).isEqualTo(125L);
    }

    @Test
    void concurrentSameKeyRequestReturns409WithoutChangingTheClaim() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String reference = PostingFixtures.reference();
        UUID key = UUID.randomUUID();
        String payload = payload(source, destination, 125, reference);
        long head = fixtures.headSequence();
        var holdingHead = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        hooks.setAfterHeadLock(() -> {
            holdingHead.countDown();
            try {
                assertThat(release.await(10, TimeUnit.SECONDS)).as("release the first posting").isTrue();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while holding the first posting", ex);
            }
        });

        MockHttpServletResponse original;
        try (var requests = Executors.newFixedThreadPool(2)) {
            var first = requests.submit(() -> mvc.perform(transfer(key, payload))
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andReturn().getResponse());
            try {
                assertThat(holdingHead.await(3, TimeUnit.SECONDS)).as("first posting holds the chain head").isTrue();
                String before = claimSnapshot(key);
                assertThat(before).contains("\"status\": \"in_progress\"");
                var duplicate = requests.submit(() -> mvc.perform(transfer(key, payload))
                        .andExpect(status().isConflict())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.code").value("idempotency_request_in_progress"))
                        .andExpect(jsonPath("$.type").value("/problems/idempotency-request-in-progress"))
                        .andReturn());
                duplicate.get(3, TimeUnit.SECONDS);
                assertThat(claimSnapshot(key)).isEqualTo(before);
            } finally {
                release.countDown();
            }
            original = first.get(5, TimeUnit.SECONDS);
        }

        UUID id = transferId(reference);
        assertThat(original.getHeader(HttpHeaders.LOCATION)).isEqualTo("/v1/transfers/" + id);
        assertCreatedReplay(key, payload, original);
        assertOneTransfer(reference, id);
        assertThat(fixtures.headSequence()).isEqualTo(head + 2);
    }

    @Test
    void changedAmountForCompletedKeyReturns422AndPreservesTheOriginalReplay() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.fundedWallet("INR", 500);
        UUID destination = fixtures.newWallet("INR");
        String reference = PostingFixtures.reference();
        UUID key = UUID.randomUUID();
        String payload = payload(source, destination, 125, reference);
        var original = mvc.perform(transfer(key, payload))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();
        UUID id = transferId(reference);
        assertThat(original.getHeader(HttpHeaders.LOCATION)).isEqualTo("/v1/transfers/" + id);
        String claim = claimSnapshot(key);
        String head = chainHeadSnapshot();
        long sourceBalance = fixtures.balance(source);
        long destinationBalance = fixtures.balance(destination);

        mvc.perform(transfer(key, payload(source, destination, 126, reference)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"))
                .andExpect(jsonPath("$.type").value("/problems/idempotency-key-reused"));
        assertThat(claimSnapshot(key)).isEqualTo(claim);
        assertCreatedReplay(key, payload, original);

        assertOneTransfer(reference, id);
        assertThat(claimSnapshot(key)).isEqualTo(claim);
        assertThat(chainHeadSnapshot()).isEqualTo(head);
        assertThat(fixtures.balance(source)).isEqualTo(sourceBalance);
        assertThat(fixtures.balance(destination)).isEqualTo(destinationBalance);
    }

    @Test
    void insufficientFundsReplaysExact422EvenAfterFunding() throws Exception {
        var fixtures = new PostingFixtures(posting, db);
        UUID source = fixtures.newWallet("INR");
        UUID destination = fixtures.newWallet("INR");
        String reference = PostingFixtures.reference();
        UUID key = UUID.randomUUID();
        String payload = payload(source, destination, 125, reference);
        var original = mvc.perform(transfer(key, payload))
                .andExpect(status().isUnprocessableContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.code").value("insufficient_funds"))
                .andExpect(jsonPath("$.type").value("/problems/insufficient-funds"))
                .andReturn().getResponse();

        var funding = fixtures.deposit(PostingFixtures.newKey(), source, 125, PostingFixtures.reference());
        assertThat(PostingFixtures.status(funding)).isEqualTo(201);
        long sourceBalance = fixtures.balance(source);
        long destinationBalance = fixtures.balance(destination);
        String head = chainHeadSnapshot();
        assertThat(sourceBalance).isEqualTo(125L);

        mvc.perform(transfer(key, payload))
                .andExpect(status().isUnprocessableContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(original.getContentType()))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().bytes(original.getContentAsByteArray()));

        assertThat(fixtures.transactionsWithReference(reference)).isZero();
        assertThat(fixtures.balance(source)).isEqualTo(sourceBalance);
        assertThat(fixtures.balance(destination)).isEqualTo(destinationBalance);
        assertThat(chainHeadSnapshot()).isEqualTo(head);
    }

    private String claimSnapshot(UUID key) {
        return db.queryForObject("SELECT to_jsonb(k)::text FROM idempotency_keys k WHERE key_hash = ?",
                String.class, IdempotencyKey.parse(key.toString()).hash());
    }

    private String chainHeadSnapshot() {
        return db.queryForObject("SELECT to_jsonb(h)::text FROM chain_head h WHERE id = 1", String.class);
    }

    private UUID transferId(String reference) {
        return db.queryForObject("SELECT id FROM transactions WHERE reference_id = ? AND type = 'transfer'",
                UUID.class, reference);
    }

    private void assertOneTransfer(String reference, UUID id) {
        assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE reference_id = ?",
                Integer.class, reference)).isEqualTo(1);
        assertThat(db.queryForList("""
                SELECT direction FROM ledger_entries WHERE transaction_id = ? AND amount = 125 ORDER BY chain_seq
                """, String.class, id)).containsExactly("D", "C");
    }

    private void assertCreatedReplay(UUID key, String payload, MockHttpServletResponse original) throws Exception {
        mvc.perform(transfer(key, payload))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(original.getContentType()))
                .andExpect(header().string(HttpHeaders.LOCATION, original.getHeader(HttpHeaders.LOCATION)))
                .andExpect(content().bytes(original.getContentAsByteArray()));
    }

    private static String payload(UUID source, UUID destination, int amount, String reference) {
        return """
                {"source_wallet_id":"%s","destination_wallet_id":"%s","amount":%d,"reference_id":"%s"}
                """.formatted(source, destination, amount, reference);
    }

    private static MockHttpServletRequestBuilder transfer(UUID key, String payload) {
        return post("/v1/transfers").header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }
}
