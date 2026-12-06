# 092 — Taipei timezone for MySQL, JVM and JDBC

Date: 2026-12-06 (Asia/Taipei). Executor: Claude Code (single writer; no independent review yet). Branch `claude/tz-taipei-mysql-jvm` from `origin/advanced-v2` @ `a21c304`. Risk: Medium (changes how every DB-default timestamp is written; no schema change).
Owner decision: "option A, set to Taipei time" after the investigation (branch `claude/tz-offset-investigation`, report in the shared notes folder, not committed).

## Problem

Order placed at Taipei 23:11 was reported by the support assistant as 15:11. `shop_order.created_at`, `order_status_history.created_at`, `shopping_cart.added_at`, `product_review.created_at`, ... are `DATETIME DEFAULT CURRENT_TIMESTAMP`, i.e. the **MySQL server clock**. The MySQL containers ran in UTC (`@@system_time_zone = UTC`, no compose file set a zone) while the JDBC URL pins `serverTimezone=Asia/Taipei` and the backend container JVM was UTC. Measured on the demo stack (order at Taipei 23:21:32):

| layer | value |
|---|---|
| raw `shop_order.created_at` | `15:21:32` (UTC wall clock) |
| API `createdAt` (JVM UTC, JDBC Taipei) | `07:21:32` — 16 h early |
| API with a Taipei JVM (e.g. backend run on the host) | `15:21:32` — 8 h early (what R3 saw) |

Connector/J treats the stored wall clock as Taipei when reading a `Timestamp`, and `Timestamp.toLocalDateTime()` renders it in the JVM zone, so the JVM zone adds a second 8 h. Application-written columns (`audit_log`, payment, coupon) used `LocalDateTime.now()` in the JVM zone and were wrong by 8 h on a UTC JVM. Why CI never saw it: `AbstractMySqlIntegrationTest` replaced the datasource URL with the Testcontainers one (no `serverTimezone`), the container and the runner were UTC, and `TimestampSerializationIntegrationTest` inserts fixed literals.

## Convention (now)

Database, JVM and JDBC are all Asia/Taipei and the stored value is the Taipei wall clock (`DATETIME`, no zone). `spring.jackson.time-zone` unchanged. Exception: password-reset tokens deliberately use UTC (`LocalDateTime.now(UTC)` / `UTC_TIMESTAMP()`); the code is unchanged.

## Change

- MySQL: `--default-time-zone=+08:00` on the `mysql` service in `docker-compose.yml`, `docker-compose.demo.yml`, `docker-compose.prod.yml` (`docker-compose.tunnel.yml` overlays prod). A fixed offset rather than `TZ=Asia/Taipei` or `--default-time-zone=Asia/Taipei`: the fixed offset works at every point of container initialization (a named zone needs the time-zone tables, which a fresh image loads only during its initialization; the extra moving part buys nothing) and `TZ` only moves the OS clock; Taiwan has no DST today (the offset would differ from named-zone Taipei only for historical dates or after a future rule change). `@@system_time_zone` stays `UTC`, `@@global.time_zone` becomes `+08:00`, which is what `NOW()` / `CURRENT_TIMESTAMP` use. **Initialization caveat (092-fix-2):** the official image's entrypoint runs `/docker-entrypoint-initdb.d` on a temporary server started as `mysqld ... --default-time-zone=SYSTEM` (`docker-entrypoint.sh`, `docker_temp_server_start`; the flag comes after the command arguments, so it overrides ours), i.e. UTC in the container. The `+08:00` flag therefore only applies after initialization, and timestamp defaults written by the init scripts were UTC: on a fresh volume the three seed orders (`02_data.sql`), their initial history rows (`11_order_status.sql` copies `shop_order.created_at`), seed products and FAQ rows read `01:03:17` for an init window of Taipei `09:03:00–09:03:28` (reproduced). Fix: `SET time_zone = '+08:00';` (session scope, harmless when a script is run by hand) at the top of the three init scripts that write timestamped rows: `02_data.sql`, `04_faq.sql`, `10_product_management.sql` (its `UPDATE product` can stamp `updated_at`). `11_order_status.sql` needs nothing: it copies the already-Taipei order times. Alternatives not chosen: `SET GLOBAL time_zone` in `01_schema.sql` (leaks into a self-managed server when the script is run by hand) and a separate `00_*.sql` file (every script list, test base class and README step would need updating).
- Backend JVM: `backend/Dockerfile` `ENTRYPOINT` now `java -Duser.timezone=Asia/Taipei $JAVA_OPTS -jar app.jar` (works without tzdata in the image and applies to every stack). Two separate things, not to be confused: the **startup argument** and the **Java default zone**. A later `-Duser.timezone=...` wins over the Dockerfile's one at JVM startup (so `JAVA_OPTS=-Duser.timezone=UTC` does win as an argument), and the flag only exists in the image. **Review fix (092-fix-1):** `EsunShoppingApplication.main` calls `TimeZone.setDefault(Asia/Taipei)` before Spring starts, so whatever the startup argument or the host zone says, the effective default zone of the running application is Taipei, for `mvn spring-boot:run`, `java -jar`, an IDE launch and Compose alike. Unit test: `EsunShoppingApplicationTimeZoneTest`. Not covered: other JVMs that do not go through `main` (a standalone Flyway CLI keeps its own JVM zone; it writes no application timestamps, and its SQL session inherits MySQL's `+08:00`).
- JDBC: `serverTimezone=Asia/Taipei` was already in `application.yml` / `application-prod.yml`; verified consistent. `forceConnectionTimeZoneToSession` not enabled (not needed once the server default matches).
- Tests: `AbstractMySqlIntegrationTest` and (092-fix-1) the two Flyway fixtures `FlywayAdoptionIntegrationTest` / `FlywayAutoConfigurationWiringIntegrationTest` start MySQL with `--default-time-zone=+08:00` and add `serverTimezone=Asia/Taipei` to the JDBC URL; `pom.xml` configures surefire with `-Duser.timezone=Asia/Taipei` (`<argLine></argLine>` property keeps `@{argLine}` valid under `-Djacoco.skip`).
- New tests: `DatabaseDefaultTimestampTimezoneIntegrationTest` (real order; raw stored value via `CAST(... AS CHAR)`, order detail, order list and timeline all within the Taipei wall-clock window around placement, ±5 s) and `PasswordResetTokenExpiryTimezoneIntegrationTest` (real `/forgot-password` path, token read from the log).

## Evidence

Baseline before the change (targeted, Docker running): AuthIntegrationTest 5, TimestampSerializationIntegrationTest 1, OrderStatusIntegrationTest 7, OrderServiceIntegrationTest 4, PaymentIntegrationTest 19, AuditLogIntegrationTest 9 → **45/45 pass**. (A first attempt had 45 initialization errors because Docker Desktop had stopped; restarting it fixed that, not a code issue.)

Red proofs for `DatabaseDefaultTimestampTimezoneIntegrationTest` (host JVM was Taipei, so these isolate each setting):

- Before any fix (UTC container, no `serverTimezone` in the test URL): `[shop_order.created_at as stored] Expecting actual: 2026-12-06T00:26:06 to be between [2026-12-06T08:26:01.06…, 2026-12-06T08:26:11.19…]`.
- Fix applied, then only `--default-time-zone` removed from the test container: same assertion fails, stored `2026-12-06T00:28`, window `08:27:55–08:28:05`.
- Fix applied, then only the surefire zone changed to UTC (DB correct): fails at `[detail createdAt] Expecting actual: 2026-12-06T00:28:42 to be between [2026-12-06T08:28:37…, 2026-12-06T08:28:47…]` — the JVM zone matters on its own.
- All settings restored: 1/1 pass.

Password-reset tokens (answers the "8.5 hours" inference from the investigation): old container setup (UTC MySQL, UTC JVM, JDBC Taipei) — a freshly issued token has `TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), expires_at) = 30601` (8 h 30 min 1 s) instead of ~1800. New setup: window 29–30 min, token accepted right after issue, token expired 1 minute ago rejected (400), token expiring in 5 minutes accepted (200); 1/1 pass. `AuthIntegrationTest` 5/5 pass under the new setup.

Real stack check (temporary compose project, removed afterwards, demo data untouched): order placed at Taipei 08:42:01 → raw `shop_order.created_at` `08:42:01`, API `createdAt` `2026-12-06T08:42:01`, timeline `08:42:01.149`; `@@global.time_zone=+08:00`; backend process `java -Duser.timezone=Asia/Taipei -jar app.jar`.

Full suite, `mvn -B clean test`: **425 tests, 0 failures, 0 errors, 1 skipped (`RetrievalEvaluationTest`, local-only), 79 report classes, "All coverage checks have been met", BUILD SUCCESS, 6:16 min.**

## Not done / limits

- Existing MySQL volumes are **not converted**: rows written before this change keep the literal wall-clock value they were stored with (DB-default columns are UTC on the old setup, including the seed products, orders, history and FAQ rows of any volume initialized before 092-fix-2, but rows the application wrote itself, e.g. `audit_log`, and password-reset `expires_at`/`used_at` were not UTC-defaulted, so they must **not** receive a blanket `+8 h`). The demo needs `docker compose -f docker-compose.demo.yml down -v`; the dev stack volume `dev-mysql-data` likewise if its data matters. Production is assumed to hold no real data yet; if that is wrong, rows need a one-off `+8 h` per column (not part of this task) before the new setting is rolled out.
- An already running MySQL container must be recreated for the new `command` to take effect (`up -d` does this).
- Columns written by the application (`audit_log`, payment, coupon, `deleted_at` via DB) were reviewed by code, not individually re-measured; the order/timeline path and reset tokens were measured. No coupon boundary test was added.
- Phase 4 M4 (admin ops dashboard) is not implemented in `advanced-v2`; the "today" window for it should be computed in Taipei time under this convention.

## Review round 1 (Codex, PR #42 @ `6abb1cd`: FAIL, 2 blocking) — fixed in 092-fix-1

1. Documented host launches (Maven, JAR, IDE) kept the host JVM zone → startup now pins Asia/Taipei (see Change). README host-run section says so.
2. The two Flyway MySQL fixtures lacked the zone flag and URL parameter → aligned with `AbstractMySqlIntegrationTest`.
3. Non-blocking doc items (JAVA_OPTS override, "zone tables", "old values are UTC") corrected above.

UTC-host smoke (requested by the review): fresh `mysql:8.0` with `--default-time-zone=+08:00` on a host port, backend started with the documented `mvn spring-boot:run` and the forked JVM given `-Duser.timezone=UTC` (confirmed in the process command line) plus `TZ=UTC`; log timestamps nevertheless carry `+08:00`. That smoke placed its order after initialization and did not look at the seed rows, which were UTC at that point (see round 2). Order placed at Taipei 08:50:01 (UTC 00:50:01): raw `shop_order.created_at` `2026-12-06 08:50:01`, raw history `08:50:01.811`, API `createdAt` `2026-12-06T08:50:01`, timeline `2026-12-06T08:50:01.811`; `/forgot-password` 200 and `TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), expires_at)` = **1800**. Backend process and the throwaway MySQL container were removed afterwards.

## Review round 2 (Codex recheck of PR #42 @ `59459d4`: 1 blocking) — 092-fix-2

Finding: the entrypoint initializes on a `--default-time-zone=SYSTEM` temporary server, so a fresh dev/demo volume held UTC seed rows next to Taipei rows for later orders. Confirmed first (see the Initialization caveat in Change): fresh `mysql:8.0` with the demo command line and `backend/DB` mounted, init window Taipei `09:03:00–09:03:28`, runtime `@@global.time_zone` `+08:00`, but `shop_order.created_at` / `order_status_history.created_at` / `product.created_at` of the seed rows `2026-12-06 01:03:17`.

After the fix, fresh volume, same check: window `09:03:40–09:04:08`, seed orders, history, products `09:03:56`, FAQ `09:03:57`. Full demo stack (temporary compose project, new volume, removed afterwards), window `09:04:18–09:05:00`: runtime `+08:00`, seed orders and their history `09:04:47(.000)`; a new order placed `09:05:01–09:05:02`: raw `2026-12-06 09:05:02`, history raw `09:05:02.327`, API `createdAt` `2026-12-06T09:05:02`, timeline `2026-12-06T09:05:02.327`.

Docs: the startup-argument / Java-default-zone wording above, README host-launch note now says a self-managed MySQL needs an effective session zone of `+08:00` (not "defaults to UTC").
