package io.github.oct8hacker.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * W1: the ledger schema and the application role's privileges (FR-1.5, FR-1.6, FR-1.11, FR-3.5,
 * FR-4.1, FR-4.4, FR-4.5, NFR-5, LD-1 to LD-9).
 *
 * <p>Every test runs as the application role and is rolled back, so the test database is left as
 * it was. A statement the database rejects is always the last one in its test.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LedgerSchemaTest {

    private static final String PERMISSION_DENIED = "42501";
    private static final String CHECK_VIOLATION = "23514";
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    // ---- migrations and seed data ------------------------------------------------------------

    @Test
    void allMigrationsAreApplied() {
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("2");
    }

    @Test
    void oneFundingAccountPerSupportedCurrencyStartsAtZero() {
        List<String> rows = jdbc.queryForList(
                "SELECT f.currency || ':' || a.stored_balance FROM funding_accounts f "
                        + "JOIN accounts a ON a.id = f.account_id ORDER BY f.currency",
                String.class);
        assertThat(rows).containsExactly("INR:0", "USD:0");
    }

    @Test
    void chainHeadStartsAtGenesis() {
        Long lastSeq = jdbc.queryForObject("SELECT last_seq FROM chain_head WHERE id = 1", Long.class);
        byte[] lastHash = jdbc.queryForObject("SELECT last_hash FROM chain_head WHERE id = 1", byte[].class);
        assertThat(lastSeq).isZero();
        assertThat(lastHash).hasSize(32).containsOnly(0);
    }

    // ---- the application role (FR-4.1) ---------------------------------------------------------

    @Test
    void applicationConnectsAsItsOwnNonSuperuserRole() {
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("ledger_app");
        assertThat(jdbc.queryForObject("SELECT rolsuper FROM pg_roles WHERE rolname = current_user",
                Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT tableowner FROM pg_tables WHERE tablename = 'ledger_entries'",
                String.class)).isNotEqualTo("ledger_app");
    }

    @Test
    void applicationCannotUpdateLedgerEntries() {
        assertRejected("UPDATE ledger_entries SET amount = amount WHERE false", PERMISSION_DENIED);
    }

    @Test
    void applicationCannotDeleteLedgerEntries() {
        assertRejected("DELETE FROM ledger_entries WHERE false", PERMISSION_DENIED);
    }

    @Test
    void applicationCannotTruncateLedgerEntries() {
        assertRejected("TRUNCATE ledger_entries", PERMISSION_DENIED);
    }

    @Test
    void applicationCannotUpdateTransactions() {
        assertRejected("UPDATE transactions SET currency = currency WHERE false", PERMISSION_DENIED);
    }

    @Test
    void applicationCannotDeleteTransactions() {
        assertRejected("DELETE FROM transactions WHERE false", PERMISSION_DENIED);
    }

    @Test
    void applicationCannotChangeAnAccountsCurrencyOrType() {
        assertRejected("UPDATE accounts SET currency = 'USD' WHERE false", PERMISSION_DENIED);
    }

    @Test
    void applicationCanUpdateBalancesAndLockAccounts() {
        UUID wallet = newWallet("INR");
        jdbc.queryForList("SELECT id FROM accounts WHERE id = ? FOR UPDATE", wallet);
        jdbc.update("UPDATE accounts SET stored_balance = stored_balance + 500 WHERE id = ?", wallet);
        assertThat(balance(wallet)).isEqualTo(500L);
    }

    // ---- balances (FR-1.11) ------------------------------------------------------------------

    @Tag("FR-1.11")
    @Tag("TQ-4")
    @Test
    void customerWalletCannotGoNegative() {
        UUID wallet = newWallet("INR");
        assertRejected("UPDATE accounts SET stored_balance = -1 WHERE id = '" + wallet + "'", CHECK_VIOLATION);
    }

    @Test
    void fundingAccountMayGoNegative() {
        UUID funding = fundingAccount("INR");
        jdbc.update("UPDATE accounts SET stored_balance = stored_balance - 10000 WHERE id = ?", funding);
        assertThat(balance(funding)).isEqualTo(-10000L);
    }

    // ---- wallets (FR-1.5) --------------------------------------------------------------------

    @Test
    void oneWalletPerUserAndCurrency() {
        UUID user = newUser();
        newWallet(user, "INR");
        UUID second = newAccount("wallet", "INR");
        assertRejected("INSERT INTO wallets (account_id, currency, user_id) VALUES ('" + second
                + "', 'INR', '" + user + "')", UNIQUE_VIOLATION);
    }

    @Test
    void walletCurrencyMustMatchItsAccount() {
        UUID user = newUser();
        UUID account = newAccount("wallet", "INR");
        assertRejected("INSERT INTO wallets (account_id, currency, user_id) VALUES ('" + account
                + "', 'USD', '" + user + "')", FOREIGN_KEY_VIOLATION);
    }

    @Test
    void aFundingAccountCannotAlsoBeAWallet() {
        UUID user = newUser();
        UUID funding = fundingAccount("USD");
        // The wallet row says 'wallet', the account says 'funding': the composite key does not match.
        assertRejected("INSERT INTO wallets (account_id, currency, user_id) VALUES ('" + funding
                + "', 'USD', '" + user + "')", FOREIGN_KEY_VIOLATION);
    }

    // ---- transactions and entries (FR-2.11, FR-3.5, FR-4.4, FR-4.5) --------------------------

    @Test
    void referenceIdIsUniqueForever() {
        newTransaction("deposit", "INR", "order-1");
        assertRejected(insertTransactionSql("transfer", "INR", "order-1"), UNIQUE_VIOLATION);
    }

    @Test
    void referenceIdFormatIsEnforced() {
        assertRejected(insertTransactionSql("deposit", "INR", "has spaces"), CHECK_VIOLATION);
    }

    @Test
    void aTransferCanBeReversedOnce() {
        UUID transfer = newTransaction("transfer", "INR", "tr-1");
        newReversal(transfer, "INR");
        assertRejected(insertReversalSql(transfer, "INR"), UNIQUE_VIOLATION);
    }

    @Test
    void aDepositCannotBeReversed() {
        UUID deposit = newTransaction("deposit", "INR", "dep-1");
        assertRejected(insertReversalSql(deposit, "INR"), FOREIGN_KEY_VIOLATION);
    }

    @Test
    void aReversalCannotBeReversed() {
        UUID transfer = newTransaction("transfer", "INR", "tr-2");
        UUID reversal = newReversal(transfer, "INR");
        assertRejected(insertReversalSql(reversal, "INR"), FOREIGN_KEY_VIOLATION);
    }

    @Test
    void aReversalHasTheOriginalsCurrency() {
        UUID transfer = newTransaction("transfer", "INR", "tr-3");
        assertRejected(insertReversalSql(transfer, "USD"), FOREIGN_KEY_VIOLATION);
    }

    @Test
    void entryAmountsArePositive() {
        UUID tx = newTransaction("deposit", "INR", "dep-2");
        UUID wallet = newWallet("INR");
        assertRejected(insertEntrySql(tx, wallet, "C", 0, 1, 1), CHECK_VIOLATION);
    }

    @Test
    void aTransactionHasOneDebitAndOneCredit() {
        UUID tx = newTransaction("deposit", "INR", "dep-3");
        UUID wallet = newWallet("INR");
        jdbc.update(insertEntrySql(tx, wallet, "C", 100, 1, 1));
        assertRejected(insertEntrySql(tx, wallet, "C", 100, 2, 2), UNIQUE_VIOLATION);
    }

    @Test
    void theChainCannotFork() {
        UUID first = newTransaction("deposit", "INR", "dep-4");
        UUID second = newTransaction("deposit", "INR", "dep-5");
        UUID wallet = newWallet("INR");
        jdbc.update(insertEntrySql(first, wallet, "C", 100, 1, 7));
        // A second entry linked to the same previous hash: two entries after one predecessor.
        assertRejected(insertEntrySql(second, wallet, "C", 100, 2, 7), UNIQUE_VIOLATION);
    }

    // ---- idempotency records (ADR-003) -------------------------------------------------------

    @Test
    void aCompletedKeyMustHaveItsResponse() {
        assertRejected("INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until) "
                + "VALUES (" + hash(1) + ", " + hash(2) + ", 'completed', gen_random_uuid(), now())",
                CHECK_VIOLATION);
    }

    @Test
    void aCompletedKeyMustKeepItsResponseBody() {
        // Without the body, a replay could not return the original bytes (FR-2.4, ADR-003 §3).
        assertRejected("INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until, "
                + "response_status, completed_at) VALUES (" + hash(5) + ", " + hash(6) + ", 'completed', "
                + "gen_random_uuid(), now(), 201, now())",
                CHECK_VIOLATION);
    }

    @Test
    void aKeyInProgressHasNoResponseYet() {
        assertRejected("INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until, "
                + "response_body) VALUES (" + hash(7) + ", " + hash(8) + ", 'in_progress', gen_random_uuid(), "
                + "now(), '{}')",
                CHECK_VIOLATION);
    }

    @Test
    void applicationCanClaimCompleteAndExpireKeys() {
        jdbc.update("INSERT INTO idempotency_keys (key_hash, fingerprint, status, owner_token, locked_until) "
                + "VALUES (" + hash(3) + ", " + hash(4) + ", 'in_progress', gen_random_uuid(), "
                + "now() + interval '30 seconds')");
        jdbc.update("UPDATE idempotency_keys SET status = 'completed', response_status = 201, "
                + "response_body = '{}', completed_at = now() WHERE key_hash = " + hash(3));
        assertThat(jdbc.update("DELETE FROM idempotency_keys WHERE key_hash = " + hash(3))).isEqualTo(1);
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void assertRejected(String sql, String sqlState) {
        assertThatThrownBy(() -> jdbc.execute(sql))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(sqlState(ex)).isEqualTo(sqlState));
    }

    private static String sqlState(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private UUID newUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, created_at) VALUES (?, now())", id);
        return id;
    }

    private UUID newAccount(String type, String currency) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO accounts (id, account_type, currency) VALUES (?, ?, ?)", id, type, currency);
        return id;
    }

    private UUID newWallet(String currency) {
        return newWallet(newUser(), currency);
    }

    private UUID newWallet(UUID user, String currency) {
        UUID id = newAccount("wallet", currency);
        jdbc.update("INSERT INTO wallets (account_id, currency, user_id) VALUES (?, ?, ?)", id, currency, user);
        return id;
    }

    private UUID fundingAccount(String currency) {
        return jdbc.queryForObject("SELECT account_id FROM funding_accounts WHERE currency = ?", UUID.class,
                currency);
    }

    private long balance(UUID account) {
        return jdbc.queryForObject("SELECT stored_balance FROM accounts WHERE id = ?", Long.class, account);
    }

    private UUID newTransaction(String type, String currency, String referenceId) {
        UUID id = UUID.randomUUID();
        jdbc.update(insertTransactionSql(id, type, currency, referenceId));
        return id;
    }

    private String insertTransactionSql(String type, String currency, String referenceId) {
        return insertTransactionSql(UUID.randomUUID(), type, currency, referenceId);
    }

    private static String insertTransactionSql(UUID id, String type, String currency, String referenceId) {
        return "INSERT INTO transactions (id, type, currency, reference_id, request_fingerprint, created_at) "
                + "VALUES ('" + id + "', '" + type + "', '" + currency + "', '" + referenceId + "', "
                + hash(9) + ", now())";
    }

    private UUID newReversal(UUID original, String currency) {
        UUID id = UUID.randomUUID();
        jdbc.update(insertReversalSql(id, original, currency));
        return id;
    }

    private String insertReversalSql(UUID original, String currency) {
        return insertReversalSql(UUID.randomUUID(), original, currency);
    }

    private static String insertReversalSql(UUID id, UUID original, String currency) {
        return "INSERT INTO transactions (id, type, currency, original_transfer_id, created_at) VALUES ('"
                + id + "', 'reversal', '" + currency + "', '" + original + "', now())";
    }

    private static String insertEntrySql(UUID tx, UUID account, String direction, long amount, long seq,
            int prevHashByte) {
        Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return "INSERT INTO ledger_entries (id, transaction_id, account_id, direction, amount, chain_seq, "
                + "prev_hash, entry_hash, format_version, key_id, created_at) VALUES ('" + UUID.randomUUID()
                + "', '" + tx + "', '" + account + "', '" + direction + "', " + amount + ", " + seq + ", "
                + hash(prevHashByte) + ", " + hash(seq + 100) + ", 1, 1, '" + createdAt + "')";
    }

    /** A 32-byte value made of one repeated byte, as a SQL literal. */
    private static String hash(long value) {
        return "decode(repeat('" + String.format("%02x", value % 256) + "', 32), 'hex')";
    }
}
