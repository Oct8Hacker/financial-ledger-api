package io.github.oct8hacker.ledger.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;

/**
 * The health check's time limits hold against the real PostgreSQL test database: a slow query and a
 * stalled, already-established connection both fail fast instead of hanging the request.
 */
@SpringBootTest
@ActiveProfiles("test")
class DatabaseHealthCheckTimeoutTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String url;

    @Value("${spring.datasource.username}")
    private String username;

    @Value("${spring.datasource.password}")
    private String password;

    @Test
    void theDefaultLimitIsAFewSeconds() {
        assertThat(DatabaseHealthCheck.NETWORK_TIMEOUT).isLessThanOrEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void aSlowQueryFailsAtTheNetworkTimeout() {
        DatabaseHealthCheck check = new DatabaseHealthCheck(
                jdbcTemplate, "SELECT pg_sleep(10)", Duration.ofSeconds(2));

        long start = System.nanoTime();
        assertThatThrownBy(check::check).isInstanceOf(DataAccessException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
    }

    @Test
    void aStalledConnectionFailsAtTheNetworkTimeout() throws Exception {
        URI database = URI.create(url.substring("jdbc:".length()));
        try (StallingTcpProxy proxy = StallingTcpProxy.start(database.getHost(), database.getPort())) {
            String proxiedUrl = "jdbc:postgresql://localhost:" + proxy.port() + database.getPath();
            SingleConnectionDataSource dataSource =
                    new SingleConnectionDataSource(proxiedUrl, username, password, true);
            try {
                JdbcTemplate proxied = new JdbcTemplate(dataSource);
                // The connection is established and working before the stall.
                assertThat(proxied.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);

                proxy.freeze();
                DatabaseHealthCheck check = new DatabaseHealthCheck(proxied, "SELECT 1", Duration.ofSeconds(2));

                long start = System.nanoTime();
                assertThatThrownBy(check::check).isInstanceOf(DataAccessException.class);

                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
            } finally {
                dataSource.destroy();
            }
        }
    }
}
