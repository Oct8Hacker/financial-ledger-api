package io.github.oct8hacker.ledger.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * W1: provisioning the application's database role (FR-4.1, PR #46 review).
 *
 * <p>Each test migrates its own scratch database on the test server as the owner role, the way the
 * application does at startup, and drops it afterwards. Role names and passwords here are throwaway
 * test values.
 */
@SpringBootTest
@ActiveProfiles("test")
class AppRoleProvisionerTest {

    private static final String ALT_DB = "ledger_w1_alt";
    private static final String SECOND_DB = "ledger_w1_second";
    private static final String REJECT_DB = "ledger_w1_reject";
    private static final List<String> DATABASES = List.of(ALT_DB, SECOND_DB, REJECT_DB);

    private static final String ALT_ROLE = "ledger_w1_alt_role";
    private static final String PRIVILEGED_ROLE = "ledger_w1_privileged";
    private static final String MEMBER_ROLE = "ledger_w1_member";
    private static final List<String> ROLES = List.of(ALT_ROLE, PRIVILEGED_ROLE, MEMBER_ROLE);

    /** A test password with every character that broke the old text-substituted SQL callback. */
    private static final String PUNCTUATED_PASSWORD = "it's a \"test\"; -- $$ \\ %L ${x} pass'word";

    @Value("${spring.datasource.url}")
    private String testDbUrl;

    @Value("${spring.datasource.username}")
    private String appUser;

    @Value("${spring.datasource.password}")
    private String appPassword;

    @Value("${spring.flyway.user}")
    private String ownerUser;

    @Value("${spring.flyway.password}")
    private String ownerPassword;

    @BeforeEach
    @AfterEach
    void dropScratchDatabasesAndRoles() throws SQLException {
        try (Connection owner = DriverManager.getConnection(testDbUrl, ownerUser, ownerPassword);
                Statement statement = owner.createStatement()) {
            for (String database : DATABASES) {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
            for (String role : ROLES) {
                statement.execute("DROP ROLE IF EXISTS " + role);
            }
        }
    }

    @Test
    void createsANonDefaultRoleWithAPunctuatedPassword() throws SQLException {
        createDatabase(ALT_DB);

        migrate(ALT_DB, ALT_ROLE, PUNCTUATED_PASSWORD);

        try (Connection app = DriverManager.getConnection(urlFor(ALT_DB), ALT_ROLE, PUNCTUATED_PASSWORD)) {
            assertThat(queryString(app, "SELECT current_user")).isEqualTo(ALT_ROLE);
            assertThat(queryString(app, "SELECT count(*) FROM funding_accounts")).isEqualTo("2");
            assertThatThrownBy(() -> execute(app, "UPDATE ledger_entries SET amount = 1"))
                    .isInstanceOf(SQLException.class)
                    .satisfies(ex -> assertThat(((SQLException) ex).getSQLState()).isEqualTo("42501"));
        }
        try (Connection owner = ownerConnection(ALT_DB)) {
            assertThat(queryString(owner, "SELECT rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication "
                    + "OR rolbypassrls FROM pg_roles WHERE rolname = '" + ALT_ROLE + "'")).isEqualTo("f");
        }
    }

    @Test
    void migratingAnotherDatabaseKeepsTheExistingRolesPassword() throws SQLException {
        createDatabase(SECOND_DB);

        // Same role as the test database's, configured with a different password.
        migrate(SECOND_DB, appUser, "a_different_test_password");

        // The application's existing credentials still work on the first database and on the new one.
        try (Connection first = DriverManager.getConnection(testDbUrl, appUser, appPassword);
                Connection second = DriverManager.getConnection(urlFor(SECOND_DB), appUser, appPassword)) {
            assertThat(queryString(first, "SELECT count(*) FROM funding_accounts")).isEqualTo("2");
            assertThat(queryString(second, "SELECT count(*) FROM funding_accounts")).isEqualTo("2");
        }
        // ... and the other password was never set.
        assertThatThrownBy(() -> DriverManager.getConnection(testDbUrl, appUser, "a_different_test_password")
                .close())
                .isInstanceOf(SQLException.class)
                .satisfies(ex -> assertThat(((SQLException) ex).getSQLState()).isEqualTo("28P01"));
    }

    @Test
    void refusesTheMigrationRoleAsTheApplicationRole() throws SQLException {
        createDatabase(REJECT_DB);

        assertThatThrownBy(() -> migrate(REJECT_DB, ownerUser, "unused_test_password"))
                .hasStackTraceContaining("migration (owner) role");
        assertNoLedgerTables(REJECT_DB);
    }

    @Test
    void refusesAnExistingPrivilegedRole() throws SQLException {
        createDatabase(REJECT_DB);
        ownerExecute("CREATE ROLE " + PRIVILEGED_ROLE + " LOGIN CREATEDB PASSWORD 'unused_test_password'");

        assertThatThrownBy(() -> migrate(REJECT_DB, PRIVILEGED_ROLE, "unused_test_password"))
                .hasStackTraceContaining("CREATEDB");
        assertNoLedgerTables(REJECT_DB);
    }

    @Test
    void refusesAnExistingRoleThatInheritsAnotherRolesPrivileges() throws SQLException {
        createDatabase(REJECT_DB);
        ownerExecute("CREATE ROLE " + MEMBER_ROLE + " LOGIN PASSWORD 'unused_test_password'");
        ownerExecute("GRANT pg_write_all_data TO " + MEMBER_ROLE);

        assertThatThrownBy(() -> migrate(REJECT_DB, MEMBER_ROLE, "unused_test_password"))
                .hasStackTraceContaining("member of another role");
        assertNoLedgerTables(REJECT_DB);
    }

    @Test
    void rejectsRoleNamesThatAreNotPlainIdentifiers() {
        for (String name : List.of("ledger_app\"; DROP TABLE accounts; --", "Ledger_App", "ledger-app", "", "1app")) {
            assertThatThrownBy(() -> new AppRoleProvisioner(name, "unused_test_password"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new AppRoleProvisioner("ledger_app", ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void migrate(String database, String role, String password) {
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(urlFor(database), ownerUser, ownerPassword)
                .locations("classpath:db/migration");
        new AppRoleProvisioner(role, password).applyTo(configuration);
        configuration.load().migrate();
    }

    private void createDatabase(String database) throws SQLException {
        ownerExecute("CREATE DATABASE " + database);
    }

    private void ownerExecute(String sql) throws SQLException {
        try (Connection owner = DriverManager.getConnection(testDbUrl, ownerUser, ownerPassword)) {
            execute(owner, sql);
        }
    }

    private Connection ownerConnection(String database) throws SQLException {
        return DriverManager.getConnection(urlFor(database), ownerUser, ownerPassword);
    }

    private void assertNoLedgerTables(String database) throws SQLException {
        try (Connection owner = ownerConnection(database)) {
            assertThat(queryString(owner, "SELECT to_regclass('public.accounts') IS NULL")).isEqualTo("t");
        }
    }

    /** The test database's JDBC URL with another database name. */
    private String urlFor(String database) {
        int query = testDbUrl.indexOf('?');
        String base = query < 0 ? testDbUrl : testDbUrl.substring(0, query);
        String parameters = query < 0 ? "" : testDbUrl.substring(query);
        return base.substring(0, base.lastIndexOf('/') + 1) + database + parameters;
    }

    private static String queryString(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getString(1);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
