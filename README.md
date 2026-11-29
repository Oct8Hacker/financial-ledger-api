# financial-ledger-api

Backend for a digital wallet backed by a tamper-evident, double-entry ledger: idempotent transfers, race-safe balances, an immutable audit trail and reconciliation. SE course project, IIIT-B.

- **Start here:** [`AGENTS.md`](AGENTS.md) has the project rules, repo layout and how the second brain works.
- **Second brain:** open the [`brain/`](brain/) folder as a vault in [Obsidian](https://obsidian.md). The entry point is [`brain/index.md`](brain/index.md).
- **Requirements:** [Final SRS](docs/srs.md) (SE-1).
- **Agent skills:** [`skills/`](skills/)
- **Stack:** Java 21, Spring Boot 4.2 and PostgreSQL 18, recorded in [`docs/adr/`](docs/adr/) (ADR-001).

## Run it locally

You need JDK 21 or newer and Docker. Maven is not needed: the Maven wrapper downloads it.

1. Start PostgreSQL 18 (creates the `ledger` and `ledger_test` databases on first start):

   ```
   docker compose up -d --wait db
   ```

2. Build, lint and run the tests (`.\mvnw.cmd` in PowerShell):

   ```
   ./mvnw verify
   ```

3. Set `LEDGER_HMAC_KEY` and a separate `LEDGER_ADMIN_KEY` from your protected key store, then start the API on port 8080. For a new ledger, generate 32 random bytes once and store them as standard padded Base64. Reuse that key on every restart. See [checkpoint operations](docs/checkpoints.md) and the [admin reconciliation endpoint](docs/reconciliation.md).

   ```
   ./mvnw spring-boot:run
   ```

4. Check it:

   ```
   curl -i http://localhost:8080/v1/health
   ```

   `200 {"status":"ok","database":"ok"}` means the API is up and can read from the database. A `503` with problem details means the database is not reachable.

The database settings default to local-only test values that match `docker-compose.yml`. To change them, set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_APP_USERNAME`, `DB_APP_PASSWORD` and `TEST_DB_URL` (see [`.env.example`](.env.example)).

Two database roles are used: Flyway runs migrations as the owner role (`DB_USERNAME`), and the app connects as its own role (`DB_APP_USERNAME`). The app role can read and insert ledger entries and transactions but can never update, delete or truncate them (FR-4.1).

- **Created once.** Before each migration, the app creates its role if it doesn't exist yet, with `DB_APP_PASSWORD` (any characters are fine). The role name must be lower-case letters, digits and underscores.
- **Never changed by a migration.** The role is shared by every database on the server (for example `ledger` and `ledger_test`), so an existing role keeps its password. To rotate it, run `ALTER ROLE <name> PASSWORD '...'` as the owner, then restart the app with the new `DB_APP_PASSWORD`.
- **Checked every time.** Startup stops with an error if a role with that name already exists but isn't a restricted role: the owner role itself, a superuser, a role with extra privileges, a member of another role, an owner of the database or its tables, or a role that can update, delete, truncate or add triggers to ledger entries or transactions, or change an account's fixed columns (checked before and after the migrations, so stray, PUBLIC and default grants are caught).
