package io.github.oct8hacker.ledger.health;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs a read-only query against the database (SRS TBD-6, SK-2.1).
 *
 * <p>The query runs inside a read-only transaction, so the health check can never change data.
 */
@Component
public class DatabaseHealthCheck {

    private final JdbcClient jdbcClient;

    public DatabaseHealthCheck(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Throws a {@link org.springframework.dao.DataAccessException} or a
     * {@link org.springframework.transaction.TransactionException} when the database is unreachable.
     */
    @Transactional(readOnly = true)
    public void check() {
        jdbcClient.sql("SELECT 1").query(Integer.class).single();
    }
}
