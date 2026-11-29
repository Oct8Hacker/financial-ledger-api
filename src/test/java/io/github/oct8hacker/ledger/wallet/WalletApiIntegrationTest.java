package io.github.oct8hacker.ledger.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2 over HTTP against PostgreSQL (FR-1.1 to FR-1.5, FR-1.12, IF-4 to IF-12). MockMvc runs in the test's
 * thread, so every request joins the test transaction and is rolled back: {@code ledger_test} stays empty.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class WalletApiIntegrationTest {

    private static final String UUID_V4 = "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    private static final String UTC_MICROS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6}Z";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** 32 random bytes in plain SQL (pgcrypto is not installed). */
    private static final String RANDOM_HASH = "decode(md5(random()::text) || md5(random()::text), 'hex')";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate db;
    /** Test-only sequence numbers, far above anything another test could have committed. */
    private long sequence = 1_000_000_000L;

    // ---- POST /v1/users (FR-1.1) -------------------------------------------------------------------

    @Test
    @Tag("FR-1.1")
    void createsAUserWithARandomIdAndNoBody() throws Exception {
        mvc.perform(post("/v1/users"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id", matchesPattern(UUID_V4)))
                .andExpect(jsonPath("$.created_at", matchesPattern(UTC_MICROS)));
        mvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated());
    }

    @Test
    @Tag("IF-4")
    void aUserBodyWithAnyFieldIs422AndBadJsonIs400() throws Exception {
        problem(mvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("{\"id\":\"x\"}")),
                422, "/problems/invalid-request-fields")
                .andExpect(jsonPath("$.errors[0].pointer").value("/id"));
        problem(mvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("{")),
                400, "/problems/invalid-json");
        problem(mvc.perform(post("/v1/users").contentType(MediaType.TEXT_PLAIN).content("{}")),
                415, "/problems/unsupported-media-type");
    }

    // ---- POST /v1/wallets (FR-1.2 to FR-1.5) --------------------------------------------------------

    @Test
    @Tag("FR-1.2")
    void createsAWalletWithZeroBalanceAndALocation() throws Exception {
        UUID user = newUser();

        MvcResult result = createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"INR\"}")
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id", matchesPattern(UUID_V4)))
                .andExpect(jsonPath("$.user_id").value(user.toString()))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.created_at", matchesPattern(UTC_MICROS)))
                .andReturn();

        String id = json(result).get("id").asString();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/v1/wallets/" + id);
        assertThat(db.queryForObject("SELECT account_type || ':' || currency || ':' || stored_balance "
                + "FROM accounts WHERE id = ?::uuid", String.class, id)).isEqualTo("wallet:INR:0");
    }

    @Test
    @Tag("FR-1.4")
    void anUnsupportedCurrencyIs422() throws Exception {
        UUID user = newUser();
        for (String currency : List.of("EUR", "inr", "")) {
            problem(createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"" + currency + "\"}"), 422,
                    "/problems/unsupported-currency")
                    .andExpect(jsonPath("$.errors[0].pointer").value("/currency"));
        }
    }

    @Test
    @Tag("FR-1.5")
    void aSecondWalletForTheSameUserAndCurrencyIs422WalletExists() throws Exception {
        UUID user = newUser();
        createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"USD\"}").andExpect(status().isCreated());

        problem(createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"USD\"}"), 422, "/problems/wallet-exists")
                .andExpect(jsonPath("$.code").value("wallet_exists"));
        createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"INR\"}").andExpect(status().isCreated());
    }

    @Test
    @Tag("IF-6")
    void anUnknownUserIs404AndAMalformedOneIs400() throws Exception {
        problem(createWallet("{\"user_id\":\"" + UUID.randomUUID() + "\",\"currency\":\"INR\"}"), 404,
                "/problems/user-not-found");
        problem(createWallet("{\"user_id\":\"not-a-uuid\",\"currency\":\"INR\"}"), 400, "/problems/invalid-user-id")
                .andExpect(jsonPath("$.errors[0].pointer").value("/user_id"));
    }

    @Test
    @Tag("IF-4")
    void missingAndUnknownWalletFieldsAre422() throws Exception {
        UUID user = newUser();
        problem(createWallet("{}"), 422, "/problems/invalid-request-fields")
                .andExpect(jsonPath("$.errors", hasSize(2)));
        problem(createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"INR\",\"balance\":1000}"), 422,
                "/problems/invalid-request-fields")
                .andExpect(jsonPath("$.errors[0].pointer").value("/balance"));
    }

    @Test
    @Tag("IF-5")
    void aWrongJsonTypeIs400() throws Exception {
        UUID user = newUser();
        problem(createWallet("{\"user_id\":\"" + user + "\",\"currency\":5}"), 400, "/problems/invalid-request")
                .andExpect(jsonPath("$.errors[0].pointer").value("/currency"));
        problem(createWallet("{\"user_id\":[],\"currency\":\"INR\"}"), 400, "/problems/invalid-request");
        problem(createWallet("{\"user_id\":\"" + user + "\",\"currency\":\"INR\",\"currency\":\"USD\"}"), 400,
                "/problems/invalid-json");
    }

    // ---- GET /v1/wallets/{walletId} (FR-1.12) -------------------------------------------------------

    @Test
    @Tag("FR-1.12")
    void returnsAWalletWithItsCurrentBalance() throws Exception {
        UUID wallet = newWallet("INR");
        postEntries(wallet, "C", 2_500);

        mvc.perform(get("/v1/wallets/" + wallet))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(wallet.toString()))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.balance").value(2_500));
    }

    @Test
    @Tag("IF-6")
    void walletLookupsAre400ForMalformedAnd404ForUnknownOrFundingIds() throws Exception {
        problem(mvc.perform(get("/v1/wallets/123")), 400, "/problems/invalid-wallet-id");
        problem(mvc.perform(get("/v1/wallets/" + UUID.randomUUID())), 404, "/problems/wallet-not-found");
        problem(mvc.perform(get("/v1/wallets/" + funding("INR"))), 404, "/problems/wallet-not-found");
        problem(mvc.perform(get("/v1/wallets/" + UUID.randomUUID() + "/transactions")), 404,
                "/problems/wallet-not-found");
    }

    @Test
    void otherMethodsAre405() throws Exception {
        mvc.perform(delete("/v1/wallets/" + newWallet("INR"))).andExpect(status().isMethodNotAllowed());
    }

    // ---- GET /v1/wallets/{walletId}/transactions (FR-1.12, IF-8) --------------------------------------

    @Test
    @Tag("IF-8")
    void listsEntriesNewestFirstAcrossCursorPages() throws Exception {
        UUID wallet = newWallet("USD");
        UUID first = postEntries(wallet, "C", 1_000);
        UUID second = postEntries(wallet, "C", 500);
        UUID third = postEntries(wallet, "D", 200);

        MvcResult page1 = mvc.perform(get("/v1/wallets/" + wallet + "/transactions").param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].transaction_id").value(third.toString()))
                .andExpect(jsonPath("$.items[0].direction").value("debit"))
                .andExpect(jsonPath("$.items[0].amount").value(200))
                .andExpect(jsonPath("$.items[0].currency").value("USD"))
                .andExpect(jsonPath("$.items[0].created_at", matchesPattern(UTC_MICROS)))
                .andExpect(jsonPath("$.items[1].transaction_id").value(second.toString()))
                .andExpect(jsonPath("$.items[1].direction").value("credit"))
                .andReturn();
        String cursor = json(page1).get("next_cursor").asString();

        mvc.perform(get("/v1/wallets/" + wallet + "/transactions").param("limit", "2").param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].transaction_id").value(first.toString()))
                .andExpect(jsonPath("$.items[0].transaction_type").value("deposit"))
                .andExpect(jsonPath("$.next_cursor").value(nullValue()));
    }

    @Test
    @Tag("IF-8")
    void aWalletWithNoEntriesHasAnEmptyLastPage() throws Exception {
        mvc.perform(get("/v1/wallets/" + newWallet("INR") + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.next_cursor").value(nullValue()));
    }

    @Test
    @Tag("IF-8")
    void invalidLimitsAndCursorsAre400() throws Exception {
        String path = "/v1/wallets/" + newWallet("INR") + "/transactions";
        for (String limit : List.of("0", "101", "abc", "-1", "1.5")) {
            problem(mvc.perform(get(path).param("limit", limit)), 400, "/problems/invalid-limit");
        }
        for (String cursor : List.of("junk", EntryCursorTestAccess.raw("v2:5"), EntryCursorTestAccess.raw("v1:0"))) {
            problem(mvc.perform(get(path).param("cursor", cursor)), 400, "/problems/invalid-cursor");
        }
        mvc.perform(get(path).param("limit", "100")).andExpect(status().isOk());
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private ResultActions createWallet(String body) throws Exception {
        return mvc.perform(post("/v1/wallets").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Every W2 problem: its type, the matching stable code (FR-1.5) and no-store, as on success (IF-12). */
    private static ResultActions problem(ResultActions actions, int status, String type) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.code").value(type.substring("/problems/".length()).replace('-', '_')))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").exists())
                .andExpect(jsonPath("$.detail").exists());
    }

    private static JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private UUID newUser() throws Exception {
        return UUID.fromString(json(mvc.perform(post("/v1/users")).andReturn()).get("id").asString());
    }

    private UUID newWallet(String currency) throws Exception {
        MvcResult result = createWallet("{\"user_id\":\"" + newUser() + "\",\"currency\":\"" + currency + "\"}")
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(json(result).get("id").asString());
    }

    private UUID funding(String currency) {
        return db.queryForObject("SELECT account_id FROM funding_accounts WHERE currency = ?", UUID.class, currency);
    }

    /**
     * Writes one deposit-shaped posting inside the test transaction, for these read-only tests (W3 posts the
     * real ones): {@code C} credits the wallet from its funding account, {@code D} debits it back. The rows are
     * not hash-chained, because W5's {@code lockHead()} reads the head once per transaction; the W2 endpoints
     * never verify the chain, and everything is rolled back.
     */
    private UUID postEntries(UUID wallet, String walletSide, long amount) {
        String currency = db.queryForObject("SELECT currency FROM accounts WHERE id = ?", String.class, wallet);
        UUID funding = funding(currency);
        UUID transaction = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS));
        db.update("INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint, created_at) "
                + "VALUES (?, 'deposit', ?, ?, decode(repeat('00', 32), 'hex'), ?)", transaction, currency,
                "w2-" + transaction, now);
        UUID debit = "C".equals(walletSide) ? funding : wallet;
        UUID credit = "C".equals(walletSide) ? wallet : funding;
        insertEntry(transaction, debit, "D", amount, now);
        insertEntry(transaction, credit, "C", amount, now);
        db.update("UPDATE accounts SET stored_balance = stored_balance - ? WHERE id = ?", amount, debit);
        db.update("UPDATE accounts SET stored_balance = stored_balance + ? WHERE id = ?", amount, credit);
        return transaction;
    }

    private void insertEntry(UUID transaction, UUID account, String direction, long amount, Timestamp createdAt) {
        sequence++;
        db.update("INSERT INTO ledger_entries (id, transaction_id, account_id, direction, amount, chain_seq, "
                + "prev_hash, entry_hash, format_version, key_id, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, " + RANDOM_HASH + ", " + RANDOM_HASH + ", 1, 1, ?)",
                UUID.randomUUID(), transaction, account, direction, amount, sequence, createdAt);
    }
}
