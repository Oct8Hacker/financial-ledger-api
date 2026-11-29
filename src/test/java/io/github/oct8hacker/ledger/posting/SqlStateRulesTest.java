package io.github.oct8hacker.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;

/** The two SQLState rules W3 relies on, without a database (ADR-002 §4, ADR-003 §4, PR #55 review). */
class SqlStateRulesTest {

    @Test
    void onlyDeadlocksAndSerializationFailuresAreRetried() {
        assertThat(retry(new SQLException("deadlock", "40P01"))).isTrue();
        assertThat(retry(new RuntimeException("wrapped", new SQLException("serialization", "40001")))).isTrue();
        assertThat(retry(new SQLException("lock timeout", "55P03"))).isFalse();
        assertThat(retry(new SQLException("statement timeout", "57014"))).isFalse();
        assertThat(retry(new IllegalStateException("no SQL at all"))).isFalse();
    }

    @Test
    void anSqlExceptionWithoutAnSqlStateIsSkippedNotACrash() {
        assertThat(retry(new SQLException("no state"))).isFalse();
        SQLException outer = new SQLException("no state", (String) null, new SQLException("serialization", "40001"));
        assertThat(retry(new RuntimeException(outer))).as("keeps walking to the nested 40001").isTrue();
    }

    @Test
    void onlyADefinitiveRejectionMeansTheCommitRolledBack() {
        assertThat(KeyedPosting.serverConfirmedRollback(new PessimisticLockingFailureException("x",
                new SQLException("could not serialize", "40001")))).isTrue();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("deadlock", "40P01"))).isTrue();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("integrity at commit", "40002"))).isTrue();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("deferred check", "23514"))).isTrue();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("deferred unique", "23505"))).isTrue();
    }

    @Test
    void anythingElseLeavesTheCommitOutcomeUnknown() {
        assertThat(KeyedPosting.serverConfirmedRollback(new DataAccessResourceFailureException("x",
                new SQLException("connection lost", "08006")))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("admin shutdown", "57P01"))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("completion unknown", "40003")))
                .as("40003: PostgreSQL itself cannot say").isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("rollback class", "40000"))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("disk full", "53100"))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("internal", "XX000"))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new SQLException("no state"))).isFalse();
        assertThat(KeyedPosting.serverConfirmedRollback(new IllegalStateException("no SQL"))).isFalse();
    }

    private static boolean retry(Throwable error) {
        return new SqlStateRetryPredicate().shouldRetry(null, error);
    }
}
