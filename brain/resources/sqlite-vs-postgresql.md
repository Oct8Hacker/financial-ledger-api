---
title: "SQLite vs PostgreSQL for a ledger"
type: research
author: coDEmaVEriCK06
created: "2026-11-06"
updated: "2026-11-07"
tags: [stage-1, research, database, sqlite, postgresql, stack]
requirements: [FR-3, FR-4, TQ-5, TQ-6, SE-6]
sources:
  - https://www.sqlite.org/whentouse.html
  - https://www.sqlite.org/foreignkeys.html
  - https://www.sqlite.org/stricttables.html
  - https://www.sqlite.org/lang_createtrigger.html
  - https://www.sqlite.org/omitted.html
  - https://www.postgresql.org/docs/current/mvcc-intro.html
  - https://www.postgresql.org/docs/current/explicit-locking.html
  - https://www.postgresql.org/docs/current/ddl-constraints.html
  - https://www.postgresql.org/docs/current/sql-createtable.html
  - https://www.postgresql.org/docs/current/sql-createtrigger.html
  - https://www.postgresql.org/docs/current/ddl-priv.html
  - https://www.postgresql.org/docs/current/sql-truncate.html
  - https://www.postgresql.org/docs/current/manage-ag-templatedbs.html
  - https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers
status: draft
---

# SQLite vs PostgreSQL for a ledger

**Summary:** SQLite allows one writer at a time and needs no setup; PostgreSQL lets many transfers write at once, enforces types and permissions, and needs a server in development and CI. We recommend PostgreSQL for version 1 (the professor confirmed it is allowed), with SQLite kept as a fallback behind a storage interface.

Research note for topic 9 (feeds the stack ADR; FR-3, FR-4, TQ-5). Part of [[stage-1-requirements]].

## Key points

### 1. How each handles concurrent writes

- **SQLite:** any number of readers, but **only one writer at a time for the whole database**. Transfers on unrelated wallets still queue behind each other. SQLite's own guidance lists high write concurrency under situations where a client/server database works better. For our demo's load, one writer would still be fast enough.
- **PostgreSQL:** uses MVCC (multiversion concurrency control), so "reading never blocks writing and writing never blocks reading". Writers lock individual rows, so only transfers that touch the **same** wallet wait for each other; others run in parallel (table-level operations such as TRUNCATE or schema changes still lock the whole table).
- Locking details for both are in [[database-locking]].

### 2. Constraints and triggers each supports

| | SQLite | PostgreSQL |
|---|---|---|
| Basic constraints | `NOT NULL`, `UNIQUE`, `PRIMARY KEY`, `CHECK`, `FOREIGN KEY` | The same, all enforced by default |
| Foreign keys | Off by default; need `PRAGMA foreign_keys = ON` on every connection | Enforced unless declared `NOT ENFORCED` (PostgreSQL 18; sql-createtable.html) |
| Column types | Flexible typing (an `INTEGER` column can hold text) unless the table is declared `STRICT` | Strict types |
| Extra constraints | Deferrable foreign keys (`DEFERRABLE INITIALLY DEFERRED`, checked at the end of the transaction; foreignkeys.html §4.2); `UNIQUE`, `PRIMARY KEY` and `CHECK` cannot be deferred | Deferrable `UNIQUE`/`FOREIGN KEY` (checked at the end of the transaction; sql-createtable.html), `EXCLUDE` constraints |
| Triggers | Row-level only (`FOR EACH ROW`); `RAISE(ABORT, ...)` cancels the statement | Row-level and statement-level; deferred constraint triggers that run at the end of the transaction |
| Permissions | None: no `GRANT` or `REVOKE` | `GRANT`/`REVOKE` per role |

What this means for us:
- **FR-4 (append-only ledger):** SQLite can only use triggers, which anyone with schema access can drop. PostgreSQL can also `REVOKE UPDATE, DELETE, TRUNCATE` from the app's role (`TRUNCATE` is a separate privilege and does not fire `ON DELETE` triggers), a stronger guarantee as long as that role does not own the tables, since an owner can re-grant its own privileges (see [[immutable-ledger-reversals]]).
- **Money as integers (TQ-6):** PostgreSQL's strict types reject text in a balance column by default; in SQLite we would need `STRICT` tables (see [[representing-money]]).
- **Debits = credits:** neither database's `CHECK` can see other rows. Only PostgreSQL offers a deferred constraint trigger (constraint triggers must be AFTER ... FOR EACH ROW) that could check the rule at the end of the transaction (see [[acid-transactions]]).

### 3. Setup locally and in CI (TQ-5)

- **SQLite, locally:** nothing to install; Python's standard library includes `sqlite3`, and a database is one file.
- **SQLite, in CI:** each test creates a fresh temporary database file. No extra services.
- **PostgreSQL, locally:** every member runs a PostgreSQL server, usually in Docker. Our proposal: a shared `docker-compose.yml` in the repository, pinned to one major version.
- **PostgreSQL, in CI:** GitHub Actions starts PostgreSQL as a **service container** next to the test job, with a health check (`pg_isready`) so tests wait until it is ready. The service container runs on the CI runner itself (the runner is the Docker host), so CI needs no external services.
- **Fresh, isolated database per run (TQ-5):** each CI job gets its own fresh PostgreSQL service container, so applying the schema at the start of the job gives the tests an isolated database. Option: build the schema once into a template and copy it with `CREATE DATABASE ... TEMPLATE ...`; the restriction is that no other session may be connected to the template while it is being copied.
- **Trap for concurrency tests:** wrapping each test in a transaction and rolling it back does not work for them, because concurrency tests use several connections, and each connection only sees committed data. Those tests need a real fresh database, or the tables cleared between tests.

### 4. Recommendation

**Our proposal: PostgreSQL for version 1.**

Reasons:
- Row-level concurrency fits FR-3: transfers on different wallets do not queue behind each other.
- Permissions (`REVOKE`) plus triggers give a stronger FR-4 guarantee than triggers alone.
- Strict types and always-on foreign keys remove two SQLite traps for money data.
- It is the kind of database production ledgers run on, which makes the design more realistic.

Costs we accept:
- Every member needs Docker (or a local install) with the same PostgreSQL version.
- CI needs a service container and a fresh-database setup.
- The project brief strongly encourages SQLite, so the stack ADR must record that the professor confirmed PostgreSQL is allowed.

Fallback: all database access goes through one storage interface (SE-6), so the project could switch to SQLite if PostgreSQL causes problems.

## How it applies to our project

- The stack ADR cites this note for the database choice.
- Topic 15 (CI) needs the PostgreSQL service container and a fresh database per run.
- Topic 14 (concurrency testing) must use a real fresh database, not transaction rollback, for multi-connection tests.

## Open questions

- Which PostgreSQL major version do we pin, in both `docker-compose.yml` and CI?
- Fresh database per test run (template clone) or per test (slower, more isolated)?
- Do all four members already have Docker working?
- Separate migration/owner role vs app role: who owns the tables?

## Sources

- SQLite: Appropriate Uses For SQLite. https://www.sqlite.org/whentouse.html
- SQLite: Foreign Key Support. https://www.sqlite.org/foreignkeys.html
- SQLite: STRICT Tables. https://www.sqlite.org/stricttables.html
- SQLite: CREATE TRIGGER. https://www.sqlite.org/lang_createtrigger.html
- SQLite: SQL Features That SQLite Does Not Implement. https://www.sqlite.org/omitted.html
- PostgreSQL: Concurrency Control, Introduction (MVCC). https://www.postgresql.org/docs/current/mvcc-intro.html
- PostgreSQL: Explicit Locking. https://www.postgresql.org/docs/current/explicit-locking.html
- PostgreSQL: Constraints. https://www.postgresql.org/docs/current/ddl-constraints.html
- PostgreSQL: CREATE TABLE. https://www.postgresql.org/docs/current/sql-createtable.html
- PostgreSQL: CREATE TRIGGER. https://www.postgresql.org/docs/current/sql-createtrigger.html
- PostgreSQL: Privileges. https://www.postgresql.org/docs/current/ddl-priv.html
- PostgreSQL: TRUNCATE. https://www.postgresql.org/docs/current/sql-truncate.html
- PostgreSQL: Template Databases. https://www.postgresql.org/docs/current/manage-ag-templatedbs.html
- GitHub Docs: Creating PostgreSQL service containers. https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers

## Links

- Related: [[stage-1-requirements]], [[database-locking]], [[immutable-ledger-reversals]], [[representing-money]], [[acid-transactions]]
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
