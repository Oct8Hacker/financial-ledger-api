package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.RequestFingerprint;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Test data and helpers for W3. Wallets are created directly (W2's endpoints don't exist yet) and funded
 * through real deposits, so every balance is backed by ledger entries. Each test uses its own wallets.
 */
final class PostingFixtures {

    private final KeyedPosting keyed;
    private final JdbcTemplate db;

    PostingFixtures(KeyedPosting keyed, JdbcTemplate db) {
        this.keyed = keyed;
        this.db = db;
    }

    /** A stand-in for W7's renderer: status from the outcome, a small JSON body, Location for a transfer. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Renderer {
        @Bean
        @Primary
        ResponseRenderer testResponseRenderer() {
            return outcome -> switch (outcome) {
                case PostingOutcome.Posted posted -> new StoredResponse(201,
                        json("posted", posted.transaction().id().toString()),
                        "transfer".equals(posted.transaction().type())
                                ? "/v1/transfers/" + posted.transaction().id() : null);
                case PostingOutcome.ReferenceReplay replay -> new StoredResponse(200,
                        json("replay", replay.original().id().toString()), null);
                case PostingOutcome.BusinessRejection rejection -> new StoredResponse(rejection.reason().status(),
                        json("rejected", rejection.reason().name()), null);
            };
        }

        private static byte[] json(String outcome, String value) {
            return ("{\"outcome\":\"" + outcome + "\",\"value\":\"" + value + "\"}").getBytes(StandardCharsets.UTF_8);
        }
    }

    UUID newWallet(String currency) {
        UUID user = UUID.randomUUID();
        UUID wallet = UUID.randomUUID();
        db.update("INSERT INTO users (id, created_at) VALUES (?, now())", user);
        db.update("INSERT INTO accounts (id, account_type, currency) VALUES (?, 'wallet', ?)", wallet, currency);
        db.update("INSERT INTO wallets (account_id, currency, user_id) VALUES (?, ?, ?)", wallet, currency, user);
        return wallet;
    }

    UUID fundedWallet(String currency, long amount) {
        UUID wallet = newWallet(currency);
        assertThat(status(deposit(newKey(), wallet, amount, reference()))).isEqualTo(201);
        return wallet;
    }

    PostingResult deposit(IdempotencyKey key, UUID wallet, long amount, String reference) {
        RequestFingerprint fingerprint = RequestFingerprint.fromValidatedRequest("POST",
                "/v1/wallets/" + wallet + "/deposits", Map.of("amount", amount, "reference_id", reference));
        return keyed.execute(key, fingerprint, new PostingCommand.Deposit(wallet, amount, reference));
    }

    PostingResult transfer(IdempotencyKey key, UUID source, UUID destination, long amount, String reference) {
        return keyed.execute(key, transferFingerprint(source, destination, amount, reference),
                new PostingCommand.Transfer(source, destination, amount, reference));
    }

    static RequestFingerprint transferFingerprint(UUID source, UUID destination, long amount, String reference) {
        return RequestFingerprint.fromValidatedRequest("POST", "/v1/transfers", Map.of("source_wallet_id", source,
                "destination_wallet_id", destination, "amount", amount, "reference_id", reference));
    }

    static IdempotencyKey newKey() {
        return IdempotencyKey.parse(UUID.randomUUID().toString());
    }

    static String reference() {
        return "w3-" + UUID.randomUUID();
    }

    static int status(PostingResult result) {
        return response(result).status();
    }

    static StoredResponse response(PostingResult result) {
        assertThat(result).isInstanceOf(PostingResult.Responded.class);
        return ((PostingResult.Responded) result).response();
    }

    static String body(PostingResult result) {
        return new String(response(result).body(), StandardCharsets.UTF_8);
    }

    long balance(UUID account) {
        return db.queryForObject("SELECT stored_balance FROM accounts WHERE id = ?", Long.class, account);
    }

    /** Credits minus debits from the ledger itself, to compare with the stored balance (FR-5.3). */
    long ledgerBalance(UUID account) {
        return db.queryForObject("SELECT COALESCE(SUM(CASE direction WHEN 'C' THEN amount ELSE -amount END), 0) "
                + "FROM ledger_entries WHERE account_id = ?", Long.class, account);
    }

    long headSequence() {
        return db.queryForObject("SELECT last_seq FROM chain_head WHERE id = 1", Long.class);
    }

    int transactionsWithReference(String reference) {
        return db.queryForObject("SELECT count(*) FROM transactions WHERE reference_id = ?", Integer.class,
                reference);
    }

    int claimRows(IdempotencyKey key) {
        return db.queryForObject("SELECT count(*) FROM idempotency_keys WHERE key_hash = ?", Integer.class,
                (Object) key.hash());
    }

    UUID fundingAccount(String currency) {
        return db.queryForObject("SELECT account_id FROM funding_accounts WHERE currency = ?", UUID.class, currency);
    }

    /** The posted transaction's ID from the test renderer's body. */
    static UUID postedId(PostingResult result) {
        String body = body(result);
        assertThat(body).contains("\"outcome\":\"posted\"");
        return UUID.fromString(body.substring(body.indexOf("\"value\":\"") + 9, body.lastIndexOf('"')));
    }
}
