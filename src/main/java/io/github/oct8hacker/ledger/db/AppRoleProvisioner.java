package io.github.oct8hacker.ledger.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.FluentConfiguration;

/**
 * Provisions and checks the application's own database role around every Flyway migrate (W1, FR-4.1).
 *
 * <p>Flyway runs as the owner role. The running application connects as a second, restricted role
 * that owns nothing and only gets the grants in {@code V2__ledger_schema.sql}. This callback:
 * <ul>
 *   <li>creates that role if it does not exist yet, with the configured password. The role name and
 *       password are sent as JDBC parameters and quoted by PostgreSQL's {@code format('%I', '%L')}, so
 *       any password, apostrophes and all, is treated as data, never as SQL;</li>
 *   <li>never changes an existing role. The role is cluster-wide and may already serve another
 *       database on the same server (for example {@code ledger} and {@code ledger_test}), so resetting
 *       its password here could lock a running application out. Rotating the password is an explicit
 *       {@code ALTER ROLE ... PASSWORD} by an operator, then a restart with the new value;</li>
 *   <li>refuses to continue if an existing role with that name is not the restricted role: the
 *       migration role itself, a superuser, a role with CREATEDB, CREATEROLE, REPLICATION or
 *       BYPASSRLS, a role that cannot log in, a member of another role, or an owner of this database or
 *       of anything in it. Granting the ledger tables to such a role would defeat FR-4.1;</li>
 *   <li>refuses to continue if the role can change ledger history: UPDATE (on any column), DELETE,
 *       TRUNCATE or TRIGGER on {@code ledger_entries} or {@code transactions}, or DELETE, TRUNCATE,
 *       TRIGGER or UPDATE of anything but {@code stored_balance} on {@code accounts}. These are the
 *       role's effective privileges, so a direct grant, a grant to PUBLIC and a default privilege all
 *       count. They are checked before the migrations (an existing database may carry a stray grant
 *       that V2's additive grants would not remove) and again after them (a default privilege applies
 *       when the tables are created);</li>
 *   <li>grants the role CONNECT on the database being migrated.</li>
 * </ul>
 *
 * <p>The role name is also the {@code app_user} placeholder in the versioned migrations. Flyway pastes
 * placeholders into the SQL text, so the name is restricted to {@link #ROLE_NAME}: a plain lower-case
 * identifier that cannot change the meaning of a statement.
 */
public final class AppRoleProvisioner implements Callback {

    /** Accepted role names: lower-case letters, digits and underscores, at most 63 characters. */
    static final Pattern ROLE_NAME = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    /** The placeholder the versioned migrations use for the role name. */
    static final String ROLE_PLACEHOLDER = "app_user";

    private static final String DUPLICATE_OBJECT = "42710";

    /**
     * Privilege checks that must all be false for the application role. Each query binds the role name
     * to every {@code ?} and is run only when its table exists.
     */
    private static final List<ForbiddenWrite> FORBIDDEN_WRITES = List.of(
            new ForbiddenWrite("ledger_entries",
                    "SELECT has_table_privilege(?, 'public.ledger_entries', 'DELETE, TRUNCATE, TRIGGER')"
                            + " OR has_any_column_privilege(?, 'public.ledger_entries', 'UPDATE')"),
            new ForbiddenWrite("transactions",
                    "SELECT has_table_privilege(?, 'public.transactions', 'DELETE, TRUNCATE, TRIGGER')"
                            + " OR has_any_column_privilege(?, 'public.transactions', 'UPDATE')"),
            new ForbiddenWrite("accounts",
                    "SELECT has_table_privilege(?, 'public.accounts', 'DELETE, TRUNCATE, TRIGGER')"
                            + " OR EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'public.accounts'::regclass"
                            + " AND attnum > 0 AND NOT attisdropped AND attname <> 'stored_balance'"
                            + " AND has_column_privilege(?, attrelid, attnum, 'UPDATE'))"));

    private final String roleName;
    private final String password;

    public AppRoleProvisioner(String roleName, String password) {
        if (roleName == null || !ROLE_NAME.matcher(roleName).matches()) {
            throw new IllegalArgumentException("The application database role name (DB_APP_USERNAME) must be "
                    + "lower-case letters, digits and underscores, starting with a letter or underscore, "
                    + "at most 63 characters; got: " + roleName);
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("The application database password (DB_APP_PASSWORD) is empty.");
        }
        this.roleName = roleName;
        this.password = password;
    }

    /** Registers this callback and the {@code app_user} placeholder on a Flyway configuration. */
    public void applyTo(FluentConfiguration configuration) {
        List<Callback> callbacks = new ArrayList<>(Arrays.asList(configuration.getCallbacks()));
        callbacks.add(this);
        configuration.callbacks(callbacks.toArray(new Callback[0]));

        Map<String, String> placeholders = new HashMap<>(configuration.getPlaceholders());
        placeholders.put(ROLE_PLACEHOLDER, roleName);
        configuration.placeholders(placeholders);
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.BEFORE_MIGRATE || event == Event.AFTER_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            Connection connection = context.getConnection();
            if (event == Event.BEFORE_MIGRATE) {
                provision(connection);
            } else {
                verifyRestricted(connection);
            }
        } catch (SQLException ex) {
            throw new FlywayException("Could not provision the application database role " + roleName
                    + " (SQLState " + ex.getSQLState() + ")", ex);
        }
    }

    @Override
    public String getCallbackName() {
        return "AppRoleProvisioner";
    }

    private void provision(Connection connection) throws SQLException {
        if (roleName.equals(queryString(connection, "SELECT current_user"))) {
            throw refuse("it is the migration (owner) role. DB_APP_USERNAME must name a separate role");
        }
        if (findRole(connection) == null) {
            create(connection);
        }
        verifyRestricted(connection);
        execute(connection, buildStatement(connection,
                "SELECT format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), ?)", roleName));
    }

    private void create(Connection connection) throws SQLException {
        String create = buildStatement(connection,
                "SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT "
                        + "NOREPLICATION NOBYPASSRLS PASSWORD %L', ?, ?)",
                roleName, password);
        Savepoint savepoint = connection.getAutoCommit() ? null : connection.setSavepoint();
        try {
            execute(connection, create);
            if (savepoint != null) {
                connection.releaseSavepoint(savepoint);
            }
        } catch (SQLException ex) {
            // Another database on the same server created it at the same moment: verify that one instead.
            if (!DUPLICATE_OBJECT.equals(ex.getSQLState())) {
                throw ex;
            }
            if (savepoint != null) {
                connection.rollback(savepoint);
            }
        }
    }

    private void verifyRestricted(Connection connection) throws SQLException {
        RoleFlags role = findRole(connection);
        if (role == null) {
            throw refuse("it does not exist after creating it");
        }
        if (role.superuser) {
            throw refuse("it is a superuser");
        }
        if (role.createDb || role.createRole || role.replication || role.bypassRls) {
            throw refuse("it has CREATEDB, CREATEROLE, REPLICATION or BYPASSRLS");
        }
        if (!role.canLogin) {
            throw refuse("it cannot log in");
        }
        if (exists(connection, "SELECT 1 FROM pg_auth_members WHERE member = ?::oid", role.oid)) {
            throw refuse("it is a member of another role and could inherit its privileges");
        }
        if (exists(connection, "SELECT 1 FROM pg_database WHERE datname = current_database() AND datdba = ?::oid",
                role.oid)) {
            throw refuse("it owns this database");
        }
        if (exists(connection, "SELECT 1 FROM pg_class WHERE relowner = ?::oid "
                + "UNION ALL SELECT 1 FROM pg_namespace WHERE nspowner = ?::oid", role.oid, role.oid)) {
            throw refuse("it owns a schema, table or other relation in this database");
        }
        for (ForbiddenWrite check : FORBIDDEN_WRITES) {
            if (tableExists(connection, check.table()) && queryBoolean(connection, check.sql(), roleName)) {
                throw refuse("it can change " + check.table() + " (UPDATE, DELETE, TRUNCATE or TRIGGER privilege;"
                        + " only INSERT and SELECT are allowed, plus UPDATE of accounts.stored_balance)."
                        + " Revoke the extra privilege");
            }
        }
    }

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        return queryBoolean(connection, "SELECT to_regclass(?) IS NOT NULL", "public." + table);
    }

    /** Runs a one-column boolean query, binding every parameter to {@code value}. */
    private static boolean queryBoolean(Connection connection, String sql, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            long parameters = sql.chars().filter(c -> c == '?').count();
            for (int i = 1; i <= parameters; i++) {
                statement.setString(i, value);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getBoolean(1);
            }
        }
    }

    private FlywayException refuse(String reason) {
        return new FlywayException("Refusing to use " + roleName + " as the application database role: " + reason
                + ". See the README (two database roles).");
    }

    private RoleFlags findRole(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT oid, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolcanlogin "
                        + "FROM pg_roles WHERE rolname = ?")) {
            statement.setString(1, roleName);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new RoleFlags(rows.getLong(1), rows.getBoolean(2), rows.getBoolean(3), rows.getBoolean(4),
                        rows.getBoolean(5), rows.getBoolean(6), rows.getBoolean(7));
            }
        }
    }

    /** Asks PostgreSQL to build a statement from bound parameters with {@code format()}'s safe quoting. */
    private static String buildStatement(Connection connection, String formatQuery, String... parameters)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(formatQuery)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getString(1);
            }
        }
    }

    private static boolean exists(Connection connection, String sql, long... oids) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < oids.length; i++) {
                statement.setLong(i + 1, oids[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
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

    private record ForbiddenWrite(String table, String sql) {
    }

    private record RoleFlags(long oid, boolean superuser, boolean createDb, boolean createRole,
            boolean replication, boolean bypassRls, boolean canLogin) {
    }
}
