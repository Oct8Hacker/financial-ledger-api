-- Flyway callback: runs before every migrate, as the owner (migration) role.
-- Creates the application's own database role if it does not exist yet and (re)sets its
-- password from the Flyway placeholders, which come from DB_APP_USERNAME / DB_APP_PASSWORD.
-- The application connects as this role. It is not a superuser and owns no tables, so it can
-- only do what the versioned migrations grant it (ADR-001, ADR-004: FR-4.1).
-- This is a callback, not a versioned migration, so the password never becomes part of a
-- migration checksum.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_user}') THEN
        EXECUTE format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT',
                       '${app_user}');
    END IF;
    EXECUTE format('ALTER ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD %L',
                   '${app_user}', '${app_password}');
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), '${app_user}');
END
$$;
