---
title: "Spring Boot for the ledger"
type: research
author: Oct8Hacker
created: "2026-11-25"
updated: "2026-11-26"
tags: [stage-2, research, stack, java, spring-boot, postgresql]
requirements: [FR-3, FR-4, TQ-5, TQ-6, SE-6, SE-7]
sources:
  - https://docs.spring.io/spring-boot/system-requirements.html
  - https://github.com/spring-projects/spring-boot/wiki/Supported-Versions
  - https://docs.spring.io/spring-boot/how-to/data-initialization.html
  - https://docs.spring.io/spring-boot/reference/data/sql.html
  - https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html
  - https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html
  - https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html
  - https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html
  - https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
  - https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.0
  - https://github.com/FasterXML/jackson-future-ideas/wiki/JSTEP-2
  - https://www.postgresql.org/support/versioning/
  - https://documentation.red-gate.com/fd/supported-databases-and-versions-143754067.html
  - https://raw.githubusercontent.com/FasterXML/jackson-databind/3.x/src/main/java/tools/jackson/databind/DeserializationFeature.java
  - https://raw.githubusercontent.com/FasterXML/jackson-databind/3.x/src/main/java/tools/jackson/databind/MapperFeature.java
  - https://github.com/FasterXML/jackson-databind/blob/3.x/src/main/java/tools/jackson/databind/cfg/CoercionConfigs.java
  - https://raw.githubusercontent.com/spring-projects/spring-framework/main/spring-jdbc/src/main/java/org/springframework/jdbc/support/SQLStateSQLExceptionTranslator.java
  - https://raw.githubusercontent.com/spring-projects/spring-framework/main/spring-jdbc/src/main/java/org/springframework/jdbc/support/SQLExceptionSubclassTranslator.java
  - https://raw.githubusercontent.com/pgjdbc/pgjdbc/master/pgjdbc/src/main/java/org/postgresql/util/PSQLException.java
  - https://docs.spring.io/spring-framework/reference/core/resilience.html
status: draft
---

# Spring Boot for the ledger

**Summary:** Spring Boot 4.2 (current in November 2026) runs on Java 17 to 27 and gives us declarative transactions, plain-SQL access through `JdbcClient`, Flyway migrations on startup, built-in retry and RFC 9457 problem details. The traps for a ledger are that `@Transactional` only works through the proxy and does not roll back on checked exceptions, and that Jackson 3 by default truncates `100.5` to `100`, which must be switched off for IF-2.

Research note for the stack decision (ADR-001). Builds on [[sqlite-vs-postgresql]] and [[database-locking]].

## Key points

### 1. Versions (checked 2026-11-25)

- **Spring Boot 4.2.0** is the latest stable release. It needs at least Java 17, works up to Java 27, and needs Spring Framework 7.1. Builds use Maven 3.6.3+ or Gradle 8.14+/9.x (system-requirements page).
- Support policy: major versions are supported "for at least 3 years", minor versions for at least 12 months; new minors ship every May and November (Supported-Versions wiki). Spring Boot 3.x is the previous generation, so a new project starts on 4.x.
- **PostgreSQL:** supported majors are 15 to 19. **19.0** came out on 2026-11-19; **18.7** is the current 18.x minor, and 18 is supported until 2030-11-14 (postgresql.org versioning page).
- **Flyway** lists PostgreSQL 12 to 18 as supported (certified); **19 is not listed yet** (Redgate supported-databases page, updated 2026-10-26).

### 2. Transactions with `@Transactional`

- It works through a proxy: only calls that come in from outside the bean are wrapped. A method calling another `@Transactional` method on the same object gets **no** new transaction behaviour (self-invocation).
- By default only unchecked exceptions (`RuntimeException`, `Error`) roll back. **A checked exception commits** unless `rollbackFor` says otherwise.
- The `isolation` attribute sets the isolation level per method; the default uses the database's own default (Read Committed in PostgreSQL, see [[isolation-levels]]).

### 3. Plain SQL with `JdbcClient`

- `JdbcClient` (Spring Framework 6.1+) is a fluent wrapper over JDBC with named parameters, e.g. `.sql("... where id = :id").param("id", id).query(...)`. It suits hand-written SQL such as `SELECT ... FOR UPDATE ... ORDER BY id` from [[database-locking]].
- Spring translates `SQLException` into its own `DataAccessException` hierarchy (default translator: `SQLExceptionSubclassTranslator`), so callers can catch database errors without vendor-specific code.
- The JDBC starter brings the HikariCP connection pool.

### 4. Migrations with Flyway

- With Flyway on the classpath, Spring Boot runs `Flyway.migrate()` **on startup**.
- PostgreSQL needs the extra module `org.flywaydb:flyway-database-postgresql`.
- Migration files live in `classpath:db/migration` and are named `V<version>__<name>.sql`. When Flyway is used, it alone should create the schema (no `schema.sql` alongside it).

### 5. Errors as RFC 9457 problem details

- `ProblemDetail` is Spring's model of an RFC 9457 problem; its `status` sets the HTTP status. Responses use `application/problem+json`.
- `ResponseEntityExceptionHandler` in a `@ControllerAdvice` turns Spring MVC's own exceptions into problem details; Spring Boot can enable this with `spring.mvc.problemdetails.enabled`. See [[rest-api-design]].

### 6. JSON with Jackson 3

- Spring Boot 4 uses **Jackson 3** (`tools.jackson` packages) by default; JSON settings moved under `spring.jackson.json.read` / `spring.jackson.json.write` (Spring Boot 4.0 migration guide).
- Jackson 3 changed some defaults: `FAIL_ON_NULL_FOR_PRIMITIVES` and `FAIL_ON_TRAILING_TOKENS` are now on, `FAIL_ON_UNKNOWN_PROPERTIES` is now off (Jackson 3.0 release notes, JSTEP-2).
- **Number coercion is lenient by default** (jackson-databind 3.x source): `DeserializationFeature.ACCEPT_FLOAT_AS_INT` defaults to on, and its documentation says that when enabled "coercion truncates value", so `100.5` sent to a `long` field becomes `100`. `MapperFeature.ALLOW_COERCION_OF_SCALARS` also defaults to on, so the string `"100"` is converted to a number. Turning off scalar coercion does **not** stop the float truncation; `ACCEPT_FLOAT_AS_INT` must be disabled (or the float-to-integer coercion set to fail) as well.

### 7. Deadlocks and retries

- Spring's default JDBC exception translator (`SQLExceptionSubclassTranslator`, since 6.0) falls back to `SQLStateSQLExceptionTranslator`, because pgjdbc's `PSQLException` extends plain `SQLException`. That translator maps SQLState class `40` to `PessimisticLockingFailureException`, except `40001`, which becomes `CannotAcquireLockException`. So a PostgreSQL deadlock (`40P01`) arrives as `PessimisticLockingFailureException` and a serialization failure (`40001`) as `CannotAcquireLockException` (Spring Framework and pgjdbc source).
- Spring Framework 7 has **built-in retry**: `@Retryable` (with `includes`, `maxRetries`, `delay`, `jitter`, `multiplier`, `maxDelay`), enabled with `@EnableResilientMethods`, plus a programmatic `RetryTemplate`. The default is 3 retries after the first failure, 1 second apart.
- Retry is always applied **outside** `@Transactional`, so "each retry attempt starts a fresh transaction" (Spring resilience docs).

## How it applies to our project

- **ADR-001:** Java 21 is inside Spring Boot 4.2's range (17 to 27). Pin **PostgreSQL 18** rather than 19: 19 is a week old and not yet on Flyway's supported list.
- **FR-3 / FR-4 / FR-2.10 / ADR-002:** every money movement is one `@Transactional` service method called from outside its bean. A **business rejection** (insufficient funds, currency mismatch, a reused `reference_id`) is a normal outcome, not an exception: the method posts no entries, stores the 422 as the key's `completed` response with the owner-guarded update (ADR-003), returns a rejected result and **commits**, so a retry replays the stored 422; the controller maps the result to the HTTP error only after the commit. **Unexpected errors** (including a guarded update that matches 0 rows) throw unchecked exceptions and roll everything back; set `rollbackFor = Exception.class` so a checked exception can never commit a half-written posting ([[acid-transactions]], [[idempotency-keys]]). Write the locking SQL by hand with `JdbcClient`.
- **TQ-5:** Flyway runs the schema on startup, so the CI PostgreSQL service container gets the schema automatically ([[github-actions-ci]]).
- **IF-10:** use `ProblemDetail` for every error, including validation errors, and set the status to 422 where the SRS requires it (Spring's default for validation errors is 400).
- **IF-2 / TQ-6:** amounts are `long` minor units. Jackson's defaults would silently truncate `100.5` to `100` and accept `"100"`, so the app's mapper disables `ACCEPT_FLOAT_AS_INT` and fails string and float coercion for integer fields. Negative tests send `100.5`, `"100"`, `0` and `-1` and expect 422 for each; rounding or truncating an amount would change the requested transfer ([[representing-money]]).
- **FR-3 / ADR-002:** retry deadlocks with `@Retryable(includes = PessimisticLockingFailureException.class)` on the money-moving `@Transactional` method, about 3 attempts in total, then return 503. The method must be the outermost transaction so each attempt really starts fresh ([[database-locking]]).
- **IF-4 / TQ-4:** `FAIL_ON_UNKNOWN_PROPERTIES` is off in Jackson 3, so extra JSON fields would be silently ignored. The SRS requires 422 for unknown fields (e.g. a client sending `"balance"`), so the app turns it back on and maps the error to 422 (mass assignment, [[input-validation-security]]).

## Open questions

- Not checked: the exact Jackson 3 builder methods for the coercion settings, and whether Spring Boot 4 has a `spring.jackson.*` property for `ACCEPT_FLOAT_AS_INT`. The skeleton PR picks the API; the negative tests prove the behaviour.
- Not checked in pgjdbc's call sites: that every `40P01` error is thrown as a plain `PSQLException`. An integration test that forces a real deadlock confirms the exception class.
- Move to PostgreSQL 19 once Flyway lists it as supported?

## Sources

- Spring Boot: System Requirements (4.2.0). https://docs.spring.io/spring-boot/system-requirements.html
- Spring Boot wiki: Supported Versions. https://github.com/spring-projects/spring-boot/wiki/Supported-Versions
- Spring Boot: Database Initialization (Flyway). https://docs.spring.io/spring-boot/how-to/data-initialization.html
- Spring Boot: SQL Databases. https://docs.spring.io/spring-boot/reference/data/sql.html
- Spring Framework: Using @Transactional. https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html
- Spring Framework: Rolling Back a Declarative Transaction. https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html
- Spring Framework: JDBC core classes, JdbcClient and SQLExceptionTranslator. https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html
- Spring Framework: Error Responses (RFC 9457). https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html
- Spring Boot 4.0 Migration Guide (Jackson 3). https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
- Jackson 3.0 release notes. https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.0
- Jackson JSTEP-2 (changed defaults). https://github.com/FasterXML/jackson-future-ideas/wiki/JSTEP-2
- PostgreSQL: Versioning Policy. https://www.postgresql.org/support/versioning/
- Redgate Flyway: Supported databases and versions. https://documentation.red-gate.com/fd/supported-databases-and-versions-143754067.html
- jackson-databind 3.x source: DeserializationFeature. https://raw.githubusercontent.com/FasterXML/jackson-databind/3.x/src/main/java/tools/jackson/databind/DeserializationFeature.java
- jackson-databind 3.x source: MapperFeature. https://raw.githubusercontent.com/FasterXML/jackson-databind/3.x/src/main/java/tools/jackson/databind/MapperFeature.java
- jackson-databind 3.x source: CoercionConfigs. https://github.com/FasterXML/jackson-databind/blob/3.x/src/main/java/tools/jackson/databind/cfg/CoercionConfigs.java
- Spring Framework source: SQLStateSQLExceptionTranslator. https://raw.githubusercontent.com/spring-projects/spring-framework/main/spring-jdbc/src/main/java/org/springframework/jdbc/support/SQLStateSQLExceptionTranslator.java
- Spring Framework source: SQLExceptionSubclassTranslator. https://raw.githubusercontent.com/spring-projects/spring-framework/main/spring-jdbc/src/main/java/org/springframework/jdbc/support/SQLExceptionSubclassTranslator.java
- pgjdbc source: PSQLException. https://raw.githubusercontent.com/pgjdbc/pgjdbc/master/pgjdbc/src/main/java/org/postgresql/util/PSQLException.java
- Spring Framework: Resilience Features (@Retryable). https://docs.spring.io/spring-framework/reference/core/resilience.html

## Links

- Related: [[sqlite-vs-postgresql]], [[database-locking]], [[isolation-levels]], [[acid-transactions]], [[rest-api-design]], [[representing-money]], [[input-validation-security]], [[github-actions-ci]]
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
