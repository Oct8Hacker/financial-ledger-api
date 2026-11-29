package io.github.oct8hacker.ledger.posting;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * A test-only connection wrapper for the lost-acknowledgement case (PR #55 review): once armed, the next
 * {@code COMMIT} on the arming thread really commits on the server, then reports a connection failure
 * ({@code 08006}) to the caller, as a network drop after the server committed would. Unarmed, every call
 * passes straight through.
 */
@TestConfiguration(proxyBeanMethods = false)
class CommitFaults {

    private static final ThreadLocal<Boolean> ARMED = ThreadLocal.withInitial(() -> false);

    /** Makes the next COMMIT on this thread succeed on the server and fail for the caller. */
    static void loseNextCommitAcknowledgement() {
        ARMED.set(true);
    }

    static void disarm() {
        ARMED.remove();
    }

    @Bean
    static BeanPostProcessor commitFaultDataSource() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                return bean instanceof DataSource source && !(bean instanceof FaultyDataSource)
                        ? new FaultyDataSource(source) : bean;
            }
        };
    }

    private static final class FaultyDataSource extends DelegatingDataSource {

        FaultyDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return wrap(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return wrap(super.getConnection(username, password));
        }

        private static Connection wrap(Connection real) {
            return (Connection) Proxy.newProxyInstance(CommitFaults.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                        Object result;
                        try {
                            result = method.invoke(real, args);
                        } catch (InvocationTargetException ex) {
                            throw ex.getCause();
                        }
                        if ("commit".equals(method.getName()) && ARMED.get()) {
                            ARMED.remove();
                            throw new SQLException("connection lost after the server committed", "08006");
                        }
                        return result;
                    });
        }
    }
}
