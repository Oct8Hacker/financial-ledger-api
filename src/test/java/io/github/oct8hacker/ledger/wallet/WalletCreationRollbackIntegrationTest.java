package io.github.oct8hacker.ledger.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Wallet creation is one transaction (FR-1.2, PR #56 review): when the {@code wallets} insert fails after the
 * {@code accounts} insert succeeded, the account row is rolled back too. No outer test transaction here, so
 * the service's own transaction commits or rolls back for real.
 *
 * <p>The only stub is {@code userExists}, which answers yes for a user that does not exist. The service then
 * inserts the account, and PostgreSQL rejects the {@code wallets} row on its foreign key to {@code users}.
 * Nothing is committed, so {@code ledger_test} stays empty.
 */
@SpringBootTest
@ActiveProfiles("test")
class WalletCreationRollbackIntegrationTest {

    @MockitoSpyBean
    private WalletRepository repository;
    @Autowired
    private WalletService wallets;
    @Autowired
    private JdbcTemplate db;

    @Test
    @Tag("FR-1.2")
    void aFailedWalletInsertRollsBackTheAccountInsert() {
        UUID missingUser = UUID.randomUUID();
        doReturn(true).when(repository).userExists(missingUser);
        long accountsBefore = count("SELECT count(*) FROM accounts");

        assertThatThrownBy(() -> wallets.createWallet(missingUser, "INR"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(sqlState(ex)).as("foreign key violation").isEqualTo("23503"))
                .hasMessageContaining("wallets");

        ArgumentCaptor<UUID> account = ArgumentCaptor.forClass(UUID.class);
        verify(repository).insertWallet(account.capture(), eq(missingUser), eq("INR"), any(Instant.class));
        assertThat(count("SELECT count(*) FROM accounts WHERE id = '" + account.getValue() + "'"))
                .as("the account insert succeeded inside the transaction, then rolled back").isZero();
        assertThat(count("SELECT count(*) FROM accounts")).isEqualTo(accountsBefore);
        assertThat(count("SELECT count(*) FROM wallets WHERE user_id = '" + missingUser + "'")).isZero();
    }

    private long count(String sql) {
        Long value = db.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private static String sqlState(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
