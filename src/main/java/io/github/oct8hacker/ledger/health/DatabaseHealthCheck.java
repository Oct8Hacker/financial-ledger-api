package io.github.oct8hacker.ledger.health;

import java.sql.Statement;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs a read-only query against the database (SRS TBD-6, SK-2.1), with hard time limits.
 *
 * <p>The query runs inside a read-only transaction, so the health check can never change data.
 *
 * <p>Time limits, so {@code GET /v1/health} always answers:
 * <ul>
 *   <li>waiting for a pooled connection: at most 5 s ({@code spring.datasource.hikari.connection-timeout});</li>
 *   <li>the query, once the connection is taken: at most {@link #NETWORK_TIMEOUT}. It is set as the JDBC
 *       network timeout on this connection only, so it covers a slow query and a database or network
 *       that stops answering mid-conversation alike. The connection is then broken and HikariCP
 *       replaces it; for a healthy connection, HikariCP restores the pool's setting when it is returned.</li>
 * </ul>
 * So the worst case is about 8 seconds. A statement query timeout is deliberately not used: when it
 * fires, the PostgreSQL driver waits for its cancel request (10 s by default), which a stalled network
 * also blocks. Other queries are not affected, apart from the pool-wide 60-second socket timeout
 * backstop in {@code application.properties}.
 */
@Component
public class DatabaseHealthCheck {

    static final Duration NETWORK_TIMEOUT = Duration.ofSeconds(3);

    private final JdbcTemplate jdbcTemplate;
    private final String query;
    private final Duration networkTimeout;

    @Autowired
    public DatabaseHealthCheck(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, "SELECT 1", NETWORK_TIMEOUT);
    }

    /** For tests: a different query or a shorter limit. */
    DatabaseHealthCheck(JdbcTemplate jdbcTemplate, String query, Duration networkTimeout) {
        this.jdbcTemplate = jdbcTemplate;
        this.query = query;
        this.networkTimeout = networkTimeout;
    }

    /**
     * Throws a {@link org.springframework.dao.DataAccessException} or a
     * {@link org.springframework.transaction.TransactionException} when the database is unreachable,
     * too slow or stalled.
     */
    @Transactional(readOnly = true)
    public void check() {
        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
            connection.setNetworkTimeout(Runnable::run, Math.toIntExact(networkTimeout.toMillis()));
            try (Statement statement = connection.createStatement()) {
                statement.execute(query);
            }
            return null;
        });
    }
}
