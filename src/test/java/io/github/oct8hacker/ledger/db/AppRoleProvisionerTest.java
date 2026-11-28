package io.github.oct8hacker.ledger.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * W1: provisioning and checking the application's database role (FR-4.1, PR #46 review).
 *
 * <p>Each test migrates its own scratch databases on the test server as the owner role, the way the
 * application does at startup. Every scratch database and role gets a name unique to this test run,
 * and only what this test created is dropped afterwards, so concurrent runs on one server and
 * unrelated databases are never touched. Role names and passwords here are throwaway test values.
 */
@SpringBootTest
@ActiveProfiles("test")
class AppRoleProvisionerTest {

    /** A test password with every character that broke the old text-substituted SQL callback. */
    private static final String PUNCTUATED_PASSWORD = "it's a \"test\"; -- $$ \\ %L ${x} pass'word";
    private static final String TEST_PASSWORD = "unused_test_password";

    /** Unique to this test (JUnit creates a new instance per test method). */
    private final String run = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final List<String> createdDatabases = new ArrayList<>();
    private final List<String> createdRoles = new ArrayList<>();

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

    /** Drops only the databases and roles this test created, databases first (they hold the grants). */
    @AfterEach
    void dropWhatThisTestCreated() throws SQLException {
        try (Connection owner = DriverManager.getConnection(testDbUrl, ownerUser, ownerPassword);
                Statement statement = owner.createStatement()) {
            for (String database : createdDatabases) {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
            for (String role : createdRoles) {
                statement.execute("DROP ROLE IF EXISTS " + role);
            }
        }
    }

    @Test
    void createsANonDefaultRoleWithAPunctuatedPassword() throws SQLException {
        String database = newDatabase("alt");
        String role = newRoleName("alt");

        migrate(database, role, PUNCTUATED_PASSWORD);

        try (Connection app = DriverManager.getConnection(urlFor(database), role, PUNCTUATED_PASSWORD)) {
            assertThat(queryString(app, "SELECT current_user")).isEqualTo(role);
            assertThat(queryString(app, "SELECT count(*) FROM funding_accounts")).isEqualTo("2");
            assertThatThrownBy(() -> execute(app, "UPDATE ledger_entries SET amount = 1"))
                    .isInstanceOf(SQLException.class)
                    .satisfies(ex -> assertThat(((SQLException) ex).getSQLState()).isEqualTo("42501"));
        }
        try (Connection owner = ownerConnection(database)) {
            assertThat(queryString(owner, "SELECT rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication "
                    + "OR rolbypassrls FROM pg_roles WHERE rolname = '" + role + "'")).isEqualTo("f");
            // Postcondition of a fresh migration: no way to change ledger history (FR-4.1).
            for (String table : List.of("ledger_entries", "transactions")) {
                assertThat(queryString(owner, "SELECT has_table_privilege('" + role + "', '" + table
                        + "', 'DELETE, TRUNCATE, TRIGGER') OR has_any_column_privilege('" + role + "', '" + table
                        + "', 'UPDATE')")).isEqualTo("f");
            }
            assertThat(queryString(owner, "SELECT string_agg(attname, ',') FROM pg_attribute "
                    + "WHERE attrelid = 'accounts'::regclass AND attnum > 0 AND NOT attisdropped "
                    + "AND has_column_privilege('" + role + "', attrelid, attnum, 'UPDATE')"))
                    .isEqualTo("stored_balance");
        }
    }

    @Test
    void migratingAnotherDatabaseKeepsTheExistingRolesPassword() throws SQLException {
        String database = newDatabase("second");

        // Same role as the test database's, configured with a different password.
        migrate(database, appUser, "a_different_test_password");

        // The application's existing credentials still work on the first database and on the new one.
        try (Connection first = DriverManager.getConnection(testDbUrl, appUser, appPassword);
                Connection second = DriverManager.getConnection(urlFor(database), appUser, appPassword)) {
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
        String database = newDatabase("owner");

        assertThatThrownBy(() -> migrate(database, ownerUser, TEST_PASSWORD))
                .hasStackTraceContaining("migration (owner) role");
        assertNoLedgerTables(database);
    }

    @Test
    void refusesAnExistingPrivilegedRole() throws SQLException {
        String database = newDatabase("priv");
        String role = newRoleName("priv");
        ownerExecute("CREATE ROLE " + role + " LOGIN CREATEDB PASSWORD '" + TEST_PASSWORD + "'");

        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("CREATEDB");
        assertNoLedgerTables(database);
    }

    @Test
    void refusesAnExistingRoleThatInheritsAnotherRolesPrivileges() throws SQLException {
        String database = newDatabase("member");
        String role = newRoleName("member");
        ownerExecute("CREATE ROLE " + role + " LOGIN PASSWORD '" + TEST_PASSWORD + "'");
        ownerExecute("GRANT pg_write_all_data TO " + role);

        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("member of another role");
        assertNoLedgerTables(database);
    }

    @Test
    void refusesAStrayWriteGrantOnAnAlreadyMigratedDatabase() throws SQLException {
        String database = newDatabase("stray");
        String role = newRoleName("stray");
        migrate(database, role, TEST_PASSWORD);

        // A role that is otherwise restricted, with one column-level UPDATE on the ledger.
        ownerExecute(database, "GRANT UPDATE (amount) ON ledger_entries TO " + role);
        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("it can change ledger_entries");

        // A grant to PUBLIC counts as well.
        ownerExecute(database, "REVOKE UPDATE (amount) ON ledger_entries FROM " + role);
        ownerExecute(database, "GRANT DELETE ON transactions TO PUBLIC");
        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("it can change transactions");

        // So does changing a fixed account column.
        ownerExecute(database, "REVOKE DELETE ON transactions FROM PUBLIC");
        ownerExecute(database, "GRANT UPDATE (currency) ON accounts TO " + role);
        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("it can change accounts");

        // With the extra grant revoked, startup works again.
        ownerExecute(database, "REVOKE UPDATE (currency) ON accounts FROM " + role);
        migrate(database, role, TEST_PASSWORD);
    }

    @Test
    void refusesADefaultPrivilegeThatGrantsLedgerWritesOnAFreshDatabase() throws SQLException {
        String database = newDatabase("default");
        String role = newRoleName("default");
        ownerExecute("CREATE ROLE " + role + " LOGIN PASSWORD '" + TEST_PASSWORD + "'");
        // Every table the owner creates in this database would give the role UPDATE.
        ownerExecute(database, "ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT UPDATE ON TABLES TO " + role);

        // The check after the migrations catches it, so the application never starts with that role.
        assertThatThrownBy(() -> migrate(database, role, TEST_PASSWORD))
                .hasStackTraceContaining("it can change ledger_entries");
    }

    @Test
    void rejectsRoleNamesThatAreNotPlainIdentifiers() {
        for (String name : List.of("ledger_app\"; DROP TABLE accounts; --", "Ledger_App", "ledger-app", "", "1app")) {
            assertThatThrownBy(() -> new AppRoleProvisioner(name, TEST_PASSWORD))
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

    /** Creates a scratch database with a name unique to this run; fails rather than reuse an existing one. */
    private String newDatabase(String purpose) throws SQLException {
        String database = "ledger_w1_" + purpose + "_" + run;
        ownerExecute("CREATE DATABASE " + database);
        createdDatabases.add(database);
        return database;
    }

    /**
     * A role name unique to this run, checked to be unused and then owned by this test, whether the test
     * creates the role itself or the provisioner creates it.
     */
    private String newRoleName(String purpose) throws SQLException {
        String role = "ledger_w1_" + purpose + "_" + run;
        try (Connection owner = DriverManager.getConnection(testDbUrl, ownerUser, ownerPassword);
                PreparedStatement statement = owner.prepareStatement("SELECT 1 FROM pg_roles WHERE rolname = ?")) {
            statement.setString(1, role);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).as("role %s already exists", role).isFalse();
            }
        }
        createdRoles.add(role);
        return role;
    }

    private void ownerExecute(String sql) throws SQLException {
        try (Connection owner = DriverManager.getConnection(testDbUrl, ownerUser, ownerPassword)) {
            execute(owner, sql);
        }
    }

    private void ownerExecute(String database, String sql) throws SQLException {
        try (Connection owner = ownerConnection(database)) {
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
