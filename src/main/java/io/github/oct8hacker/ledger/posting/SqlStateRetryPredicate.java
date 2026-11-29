package io.github.oct8hacker.ledger.posting;

import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.Set;
import org.springframework.resilience.retry.MethodRetryPredicate;

/**
 * Retries a posting attempt only for a deadlock ({@code 40P01}) or a serialization failure ({@code 40001})
 * anywhere in the cause chain, whatever exception class carries it (ADR-001, ADR-002 §4). Nothing else is
 * retried: not a lock timeout ({@code 55P03}), a statement timeout ({@code 57014}) or a lost claim.
 */
public class SqlStateRetryPredicate implements MethodRetryPredicate {

    static final Set<String> RETRYABLE = Set.of("40P01", "40001");

    @Override
    public boolean shouldRetry(Method method, Throwable throwable) {
        return isRetryable(throwable);
    }

    static boolean isRetryable(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            // getSQLState() may be null; Set.of(...).contains(null) would throw, so skip it and keep looking.
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && RETRYABLE.contains(sql.getSQLState())) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }
}
