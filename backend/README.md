# NeighborTrade Backend

## V13 版本说明

交易协商入口在 module/negotiation，正式建单复用 ReservationService。仅使用隔离的 MySQL 8.4.13，核对 V14 迁移和 80 表权限后执行全量测试。见[接口](../docs/api/v13.md)和[回归](../docs/quality/v13-regression-report.md)。

## 历史记录

历史记录 · 2026-12-09验收修复，七个业务模块，完整换物与平台治理已实现；结构化交易意向使用获准V9。V1–V8字节保持不变，不实施原字段长度扩展。最终全量458项（454通过、4 Windows符号链接跳过），前端26项及严格构建通过。

当前部署以项目根README、docs/deployment/README.md为准；用户/管理员手册及真实结果见docs/user、docs/admin、docs/quality。测试仅连接隔离3308/neighbortrade_backend_test；项目Compose迁移自己的容器库。不操作MySQL80/3306，不升级原生旧neighbortrade_dev。

下文为各历史阶段的技术说明与当时验证记录，包含旧范围、旧测试数和当时未新增V8的描述，不能代替当前版本验收；历史启动命令不得用于原有数据库。

## Stack

| Component | Version / choice |
|---|---|
| Java | 17 |
| Spring Boot | 3.5.16 |
| Maven | 3.9.16 |
| Database | MySQL 8.4.13 (isolated instance; never MySQL80/3306) |
| Persistence | Spring Data JPA + Hibernate, `ddl-auto=validate` |
| Migration | Flyway 11.20.3 (`flyway-core` + `flyway-mysql`) |
| JDBC driver | `com.mysql:mysql-connector-j` managed by Spring Boot |
| Security | Spring Security + stateless JWT (JJWT 0.12.6) |
| Tests | JUnit 5, Spring Boot Test, MockMvc, TestRestTemplate |

### Why JPA instead of plain JDBC?

The verified schema is already fixed and the next phase will need entity mapping
for the domain modules. JPA gives a standard place for that mapping and lets us
enforce `ddl-auto=validate` explicitly. Existing entities are validated against the schema; Hibernate does not create
or alter tables. The code uses both JPA repositories and JdbcTemplate, with
explicit JDBC locking for product/reservation/cancellation writes. The choice
keeps the verified schema and transaction boundaries under application control.

### Flyway version note

Spring Boot 3.5.16 manages Flyway 11.7.2, which predates MySQL 8.4 support. This
project overrides Flyway to **11.20.3** and includes `flyway-mysql`.

Redgate's current support matrix does **not** list MySQL 8.4 as a verified MySQL
version (it lists 5.7, 8.0, 9.4 and some earlier 8.x lines). Flyway 11.20.3 is
therefore used as the newest practical 11.x line, and its behavior on MySQL 8.4
is validated by the integration tests in this repository. **This is not a claim
of official MySQL 8.4 certification.** Verify the current Redgate support matrix
again before production and before upgrading Flyway.

## Database accounts and permissions

Two separate accounts are required. They must not share a password.

| Account | Purpose | Privileges |
|---|---|---|
| `neighbortrade_app` | Application runtime DataSource | `SELECT, INSERT, UPDATE, DELETE` on business tables only; **no** `CREATE`, `ALTER`, `DROP`, `INDEX`, `REFERENCES`, and **no** access to `flyway_schema_history` |
| `neighbortrade_migrator` | Flyway schema migration only | `SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES` on the target schema |

The application account is not a superuser and must never be `root`.

The commands below are for a dedicated local MySQL 8.4 instance. Do not run them
against the existing `MySQL80` service on port 3306.

### 1. Create the database and both users first

```sql
CREATE DATABASE neighbortrade_dev
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE neighbortrade_backend_test
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Passwords come from a secret store/CI secret; these are placeholders.
CREATE USER 'neighbortrade_app'@'127.0.0.1'
  IDENTIFIED BY '<app-password>';
CREATE USER 'neighbortrade_migrator'@'127.0.0.1'
  IDENTIFIED BY '<migrator-password>';
```

Do not `GRANT` to a user before `CREATE USER`; MySQL will reject it with
`ERROR 1410 (42000): You are not allowed to create a user with GRANT`.

### 2. Grant the migrator, then migrate

The migration account gets DDL and DML. See
[scripts/grant-migrator.sql](scripts/grant-migrator.sql):

```sql
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES
  ON neighbortrade_dev.* TO 'neighbortrade_migrator'@'127.0.0.1';
```

Run Flyway with this account (the application's `FLYWAY_DB_*` variables below).
For production, run migration as a separate deployment step, not from the
long-running application process.

### 3. Grant the application account on business tables only

After V1-V7 exist, apply the generated 31-table grants in
[scripts/grant-app.sql](scripts/grant-app.sql). It grants DML on each business
table and deliberately omits `flyway_schema_history`:

```sql
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.roles
  TO 'neighbortrade_app'@'127.0.0.1';
-- ... one GRANT per business table; see scripts/grant-app.sql
```

The application account cannot read or modify `flyway_schema_history`, and
cannot execute `CREATE TABLE` or `DROP TABLE`.

### 4. First migration on a completely empty database

Production (recommended): create the database/users, grant only the migrator,
run Flyway as a deployment job, then grant the application account on the
31 business tables and start the application with `FLYWAY_ENABLED=false`.

Local development with Spring Boot auto-migration has a bootstrap wrinkle: on a
completely empty schema, the application account needs at least one table
privilege to be allowed to open the database, but no business table exists yet.
For local-only provisioning, use a temporary database-level DML grant:

```sql
-- LOCAL BOOTSTRAP ONLY, before the first application start
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.* TO 'neighbortrade_app'@'127.0.0.1';
```

Start the application once with both account sets. Flyway uses
`neighbortrade_migrator` to apply V1-V7; the application uses
`neighbortrade_app` and `/api/health` should return UP. Then tighten the app
account:

```sql
-- Remove the temporary broad grant.
REVOKE SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.* FROM 'neighbortrade_app'@'127.0.0.1';

-- Re-apply DML only on the 31 business tables.
SOURCE scripts/grant-app.sql;
```

After this, the app can no longer read `flyway_schema_history` or run any DDL.
Do not use the temporary broad grant in production.

For the isolated test database, the same two accounts are used; the test account
needs the 31 per-table grants after migration. Copy `scripts/grant-app.sql` and
replace `neighbortrade_dev` with `neighbortrade_backend_test` before applying it.
The tests never use `root` as the application or Flyway account; `root` is used
only by the disposable instance setup to create the database/users.

## Configuration

Copy `.env.example` to `.env` and fill in local values. `.env` is ignored by Git:

```powershell
Copy-Item .env.example .env
```

Relevant variables:

- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` — application runtime connection.
- `FLYWAY_DB_URL`, `FLYWAY_DB_USERNAME`, `FLYWAY_DB_PASSWORD` — separate Flyway
  connection and migration account.
- `FLYWAY_ENABLED` — set `false` when migrations are run by a deployment job.
- `JWT_SECRET` — HMAC signing secret, at least 32 random bytes. Required; do not
  commit a real value. JJWT selects HS512 for the current 64-byte test secret.
- `IMAGE_STORAGE_ROOT` / `neighbortrade.storage.image-root` — read-only local
  object root for product images. Empty disables image delivery.
- `JWT_ACCESS_TOKEN_MINUTES` — access token lifetime, default `30`.
- `JWT_ISSUER` — token issuer, default `neighbortrade`.
- `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` — application account for
  integration tests.
- `TEST_FLYWAY_DB_URL`, `TEST_FLYWAY_DB_USERNAME`, `TEST_FLYWAY_DB_PASSWORD` —
  migrator account for integration tests.
- `SERVER_PORT` — application port, default `8080`.

The application DataSource and Flyway DataSource can point at the same schema
with different users. Never commit real credentials. Production should inject
them from a secret manager or CI secret, not from `.env`.

## Migrations

V1-V7 are copied byte-for-byte from `../database/migration/` into
`src/main/resources/db/migration/` and are loaded by Flyway at startup.

The original and copied files were checked with SHA-256; all seven pairs match.
See [MIGRATION-SHA256.txt](MIGRATION-SHA256.txt). Do not edit either set. Once
Flyway has applied V1-V7, any change must be a new V8+ migration.

## Run

With the isolated MySQL 8.4 instance running and `.env` configured:

```powershell
mvn spring-boot:run
```

or build and run the jar:

```powershell
mvn clean package
java -jar target/neighbortrade-backend-0.1.0-SNAPSHOT.jar
```

Health endpoints:

- `GET http://127.0.0.1:8080/api/health` — unified response plus `SELECT 1` database probe.
- `GET http://127.0.0.1:8080/actuator/health` — Actuator health.

## Tests

With `.env` containing `JWT_SECRET`, `TEST_DB_*` and `TEST_FLYWAY_DB_*`
(application and migrator accounts respectively):

```powershell
mvn clean test
```

The integration tests require a reachable MySQL 8.4 test database with both
accounts configured. They verify:

- Spring application context startup.
- Database connection with the application account and MySQL 8.4 product version.
- Application account `SELECT`, `INSERT`, `UPDATE`, `DELETE`.
- Application account cannot `CREATE TABLE` or `DROP TABLE` (MySQL 1142).
- Application account cannot read `flyway_schema_history`.
- 31 application tables, 31 primary keys, 73 foreign keys, 156 CHECK constraints, 8 generated columns.
- Flyway schema version 7, seven successful history entries, no pending migrations.
- Flyway history was written by `neighbortrade_migrator`, proving a separate connection.
- The composite punishment/suspension foreign key has two columns and correct order.
- `/api/health` and `/actuator/health`.
- Unified success/failure response shape and JSON 401/403.
- Global exception handling, including malformed JSON and non-leakage of unexpected exception messages.
- Registration, duplicate account rejection, BCrypt storage and forced USER role.
- Correct/wrong password login, restricted account login, generic credential errors.
- Valid, missing, expired and wrong-signature JWT behavior.
- USER 403 and ADMIN 200 on the admin permission probe.
- Status change invalidating an already-issued token.
- Password boundaries: 8 ASCII, 64 ASCII, 7 characters, 65 characters, 24 Chinese
  characters (72 bytes), 25 Chinese characters (75 bytes), and an overlong login
  attempt proving no BCrypt truncation.
- Product stage 0: COMPLETED+LISTED corrupt-data exclusion; verified JPEG/PNG content and MIME; audit/listing/seller/category visibility rules; active
  reservation derivation for PENDING, ACCEPTED, CANCEL_PENDING and PLATFORM_REVIEW;
  terminal reservation release; FREE/RESERVED list filters; public detail;
  category tree with inactive ancestors and cycles; banned sellers, inactive
  categories, hidden states and SOLD all hidden; public image access and path
  traversal rejection.

Local verification (2026-11-30):

```text
Java 17.0.20.1
Spring Boot 3.5.16
Maven 3.9.16
MySQL 8.4.13 (isolated 127.0.0.1:3308)
Flyway 11.20.3
Connector/J 9.7.0
JJWT 0.12.6

mvn clean test
Tests run: 225, Failures: 0, Errors: 0, Skipped: 4
```

The application was started with `FLYWAY_ENABLED=false` on the migrated test
database using `neighbortrade_app`; Flyway was not invoked, JPA validation passed,
and `/api/health` returned `code=OK`/`database=UP`. Real HTTP requests verified
register (201), login (200), `/api/auth/me` (200), no-token 401, USER-on-admin 403,
malformed JSON 400, and ADMIN login + admin probe 200. Password HTTP checks:
8 ASCII and 64 ASCII register 201; 24 Chinese characters (72 UTF-8 bytes) register
and login 200; 7 characters, 65 characters, 25 Chinese characters and a 73-byte
login attempt return 400 without password echo or stack trace.

## Product API (stage 0, read-only)

Public endpoints:

| Method | Path | Description |
|---|---|---|
| GET | `/api/categories/tree` | Active category tree; branches under inactive ancestors and cycles are omitted |
| GET | `/api/products` | Public product page; default `availability=FREE` |
| GET | `/api/products/{id}` | Public detail; FREE and RESERVED products are visible |
| GET | `/api/products/{productId}/images/{imageId}` | Public image bytes; same visibility rule as detail |

`GET /api/products` parameters:

- `page` (0-based), `size` (1-50), `sort` (`newest`, `oldest`, `price_asc`, `price_desc`)
- `keyword`, `categoryId`, `provinceCode`, `cityCode`, `conditionCode`
- `availability` (`FREE`, `RESERVED`, `ALL`; default `FREE`)

Visibility is centralized in `ProductVisibilityPolicy`: audit `APPROVED`, listing
`LISTED`, seller `ACTIVE`, category branch active, and listing not `SOLD`.
Availability is derived from `reservations`; it is never stored in `products`.
`PENDING`, `REJECTED`, `DRAFT`, `DELISTED`, `SOLD`, banned sellers and inactive
category branches are not public.

Image delivery is read-only and uses `IMAGE_STORAGE_ROOT` / `neighbortrade.storage.image-root`.
Only `storage_provider=LOCAL` images under the configured root can be served; the
object key comes from the database, is normalized and re-checked against the root,
and is never taken from the request. Only JPEG and PNG signatures are accepted;
the stored `mime_type` must match the detected bytes, otherwise access is denied.
Image responses use `Cache-Control: no-store` and `X-Content-Type-Options: nosniff`.
Uploads, edits, audit and listing changes are intentionally not implemented in
stage 0.

A `COMPLETED` reservation combined with a still-`LISTED` product is treated as
corrupt data and hidden from list, detail and image access. It is never silently
repaired or converted to SOLD.

The cross-module lock order is documented in
[docs/architecture/product-reservation-locking.md](../docs/architecture/product-reservation-locking.md).

## Product API (stage 1, owner writes)

Authenticated `USER` endpoints:

| Method | Path | Description |
|---|---|---|
| POST | `/api/products` | Create own product; seller from JWT, initial `PENDING/DRAFT` |
| PUT | `/api/products/{id}` | Replace own editable product content |
| GET | `/api/my/products/{id}` | Owner management detail |

Ownership is checked server-side. `sellerId`, `id`, `auditStatus`,
`listingStatus` and availability are not accepted from request JSON. Product
updates use a row lock plus `expectedUpdatedAt`; stale versions return 409.
Active reservations, `LISTED`, and `SOLD` products cannot be edited. An
`APPROVED` unlisted product returns to `PENDING` after content changes; a
`REJECTED` product remains `REJECTED` until an explicit future resubmission.

Every successful create/edit inserts a `PRODUCT_CREATED`/`PRODUCT_UPDATED`
record into `audit_logs` in the same transaction. Audit actors come from the
authenticated principal, never from request JSON.

## Product Image API (stage 2)

Authenticated `USER` owner endpoints:

| Method | Path | Description |
|---|---|---|
| POST | `/api/my/products/{id}/images` | Multipart upload with `Idempotency-Key`; JPEG/PNG, max 10 MiB, max 9 images |
| GET | `/api/my/products/{id}/images` | Owner image list |
| GET | `/api/my/products/{id}/images/{imageId}/content` | Owner-only preview, including PENDING/DRAFT products |
| PUT | `/api/my/products/{id}/images/order` | Replace order with all image IDs |
| PUT | `/api/my/products/{id}/images/{imageId}/cover` | Set the single cover |
| DELETE | `/api/my/products/{id}/images/{imageId}` | Delete image and promote the next cover |

Security and storage rules:

- Seller and ownership are derived from the JWT principal.
- The upload requires a strict UUID `Idempotency-Key` header. A repeat with the
  same product, key and content returns the original image; different content
  under the same key returns `IDEMPOTENCY_CONFLICT`.
- File content is decoded with ImageIO and re-encoded; a signature alone is not
  accepted. Dimensions are read from the image header before full decode:
  maximum 8192 px per side and 20,000,000 total pixels.
- Only JPEG/PNG; declared MIME must match the actual decoded format.
- Object keys are server-generated as
  `products/{productId}/idem/{idempotencyKey}/{sha256}.{jpg|png}`; existing keys
  are never overwritten.
- Publishing uses an atomic hard-link or atomic create-reservation; two writers
  for the same key cannot both succeed.
- Every existing path component is checked for symbolic links; absolute, `..`,
  symlink-file, and symlink-directory paths are rejected.
- Management responses include `previewUrl`; public `imageUrl` is unchanged. The owner preview returns `Cache-Control: no-store` and
  `X-Content-Type-Options: nosniff` without changing the public image route.
- Files stay under `IMAGE_STORAGE_ROOT`; uploaded files are checked for size,
  path containment, and regular-file status.
- Products that are `LISTED`, `SOLD`, or have active reservations cannot have
  image mutations.
- Image writes lock the `products` row first. Reorder uses a temporary offset
  before assigning final `0..n-1` orders; cover changes clear the old cover before
  setting the new one.
- A cover delete promotes the remaining image with the lowest sort order. No
  remaining images means no cover.
- Upload files are deleted on transaction rollback. Delete files are removed
  after commit; a failed physical delete is recorded through
  `PRODUCT_IMAGE_FILE_CLEANUP_FAILED` audit and the application log. There is no
  automatic background orphan scanner; this is a known limitation.
- Audit action types: `PRODUCT_IMAGE_UPLOADED`, `PRODUCT_IMAGE_DELETED`,
  `PRODUCT_IMAGE_REORDERED`, `PRODUCT_IMAGE_COVER_CHANGED`.

## Product Audit and Listing API (stage 3)

Seller endpoints (`ROLE_USER`, owner only):

| Method | Path | Description |
|---|---|---|
| POST | `/api/my/products/{id}/submit-audit` | Submit a complete product for review |
| GET | `/api/my/products/{id}/audit-history` | Current audit state and full decision history |
| POST | `/api/my/products/{id}/list` | List an approved product |
| POST | `/api/my/products/{id}/delist` | Delist an owned listed product |

Auditor/admin endpoints (`AUDITOR` or `ADMIN`):

| Method | Path | Description |
|---|---|---|
| GET | `/api/auditor/products/pending?page=0&size=20&sort=oldest` | Submitted, unhandled products only |
| GET | `/api/auditor/products/{id}` | Full review detail and history |
| GET | `/api/auditor/products/{id}/images/{imageId}/content` | Review image content |
| POST | `/api/auditor/products/{id}/approve` | Approve; does not list |
| POST | `/api/auditor/products/{id}/reject` | Reject with required reason |

Admin endpoint (`ROLE_ADMIN`):

| Method | Path | Description |
|---|---|---|
| POST | `/api/admin/products/{id}/force-delist` | Force delist a listed product; reason required |

`PENDING + DRAFT` alone means an unsubmitted draft. Because
`product_audits.decision` only supports `APPROVED`/`REJECTED`, submission is
recorded as `audit_logs.action_type='PRODUCT_SUBMITTED_FOR_AUDIT'`; an open
submission means the latest lifecycle event for the product is the submission
event. Lifecycle events are ordered by the monotonic Snowflake `id`;
`created_at` is retained for display and audit only. This is the minimal
V1–V7-compatible representation. See
[`docs/architecture/product-audit-workflow.md`](../docs/architecture/product-audit-workflow.md).

Workflow invariants:

- The open-submission check is based on the latest lifecycle event in
  `audit_logs` (`PRODUCT_SUBMITTED_FOR_AUDIT`/`PRODUCT_AUDIT_APPROVED`/
  `PRODUCT_AUDIT_REJECTED`), ordered by the monotonically generated Snowflake
  `id`; `created_at` does not decide lifecycle order. Equal, backward, and
  cross-restart timestamp tests are included.
- At startup the generator is restored from a global high-water mark over all
  application-generated BIGINT primary keys in V1-V7, including user, product,
  image, audit, reservation, review, punishment, notification and task tables;
  this happens after Flyway completes. A future high-water mark fails startup
  rather than generating a smaller id.
- AUDITOR and ADMIN cannot approve or reject their own products; the check uses
  the authenticated actor id and the database seller id.

- Listing requires `APPROVED`, a valid cover image, no active reservation, and
  is possible only from `DRAFT` or `DELISTED`.
- Audit approval/rejection never changes listing status.
- Submitted products cannot be edited or have images changed.
- `product_audits` is append-only; `(product_id, audit_round)` remains unique.
- All workflow writes lock `products` first and write `audit_logs` in the same
  transaction.
- Active reservations block submission, audit, listing, delisting, and forced
  delisting; reservation rows are never modified.

## Authentication API

### Endpoints

| Method | Path | Access | Description |
|---|---|---|---|
| POST | `/api/auth/register` | public | Register a normal USER |
| POST | `/api/auth/login` | public | Login with username, email or phone |
| GET | `/api/auth/me` | authenticated | Current user summary |
| GET | `/api/admin/ping` | ADMIN only | Permission probe, not a business workflow |

Registration body:

```json
{
  "username": "alice_01",
  "email": "alice@example.com",
  "phone": null,
  "password": "ChangeMe123!",
  "displayName": "Alice"
}
```

At least one of `email` or `phone` is required. `username` is unique
case-insensitively; both contact fields have their own unique indexes. The
password is stored only as a BCrypt hash. The request does not accept `roles`,
`status` or any admin/audit flag; unknown fields such as `"role": "ADMIN"` are
ignored and the account is always created as `ACTIVE` with the database `USER`
role.

Login body:

```json
{
  "identifier": "alice_01",
  "password": "ChangeMe123!"
}
```

`identifier` can be a username, email or phone. Unknown account, wrong password
and restricted account all return the same `401 INVALID_CREDENTIALS` response.

Login response contains an access token and a public user summary. It never
contains the password hash, email or phone.

### Password length policy

Both registration and login apply the same `PasswordPolicy`:

- 8-64 Unicode code points (characters).
- At most **72 UTF-8 bytes**, BCrypt's input limit.
- Passwords are never silently truncated.
- A password that is 8-64 characters but exceeds 72 UTF-8 bytes (for example,
  more than 24 Chinese characters) is rejected.
- Invalid lengths return `400 VALIDATION_ERROR`; an overlong login password does
  not reach BCrypt and cannot match a 72-byte prefix.

The rule is implemented as a Bean Validation constraint (`@ValidPassword`) on
both DTOs and is also enforced by `AuthService` as defense in depth.

### JWT design

- Algorithm: HMAC-SHA via JJWT (it selects HS512 for the current 64-byte test
  secret; the key must still be at least 32 bytes).
- Lifetime: 30 minutes by default (`JWT_ACCESS_TOKEN_MINUTES`).
- Claims: `sub` (user id), `roles` (role codes), `iss`, `iat`, `exp`, `jti`.
- No password hash, email, phone, display name or address is placed in the token.
- The JWT filter extracts only the subject, then reloads the user, current roles,
  account status and active restrictions from the database on every request.
  Roles stored in the token are informational and are **not** trusted for
  authorization.
- Expired, malformed, wrong-issuer and wrong-signature tokens are treated as
  unauthenticated and return the unified 401 response.
- There is no refresh token, logout blacklist or token revocation list in this
  phase. Status/restriction checks per request mean a disabled/banned account
  cannot keep using an old token. A role change also takes effect on the next
  request.

### Role matrix

The actual V7 database records are:

| Role code | Intended use |
|---|---|
| `USER` | Normal registered user |
| `AUDITOR` | Reviewer/auditor (商品审核、纠纷调查、证据审查) |
| `ADMIN` | Platform administrator |

The product description sometimes calls the reviewer role `REVIEWER`; the
database and JWT use **`AUDITOR`**. No `REVIEWER` role is created, because roles
must match the frozen V7 records.

`@PreAuthorize("hasRole('ADMIN')")` protects `/api/admin/ping`; a USER token gets
403 and an ADMIN token gets 200. `@EnableMethodSecurity` is enabled for future
`AUDITOR`/`ADMIN` endpoints.

### Account status and restrictions

- Login requires `users.status = ACTIVE`.
- `SUSPENDED`, `BANNED` and `DEACTIVATED` cannot log in.
- Active `PERMANENT_BAN`, `TEMPORARY_SUSPENSION` or `FEATURE_RESTRICTION`
  punishments with scope `ACCOUNT`, `LOGIN` or `ALL` also block login; temporary
  punishments are honored only while `end_at > now`.
- `WARNING`, `CONTENT_REMOVAL`, `PAUSED`/`REVOKED` punishments and scopes limited
  to listing/trading/communication do not block login by this module.
- The same policy is checked on every authenticated request, so an existing JWT
  stops working immediately after a ban/status change.
- Full punishment lifecycle, suspension scope subsets, appeal-based restoration
  and account-association decisions remain for later modules. This module only
  reads the existing punishment rows; it does not create or modify them.

### Security notes

- All paths except registration, login and health/info are authenticated by default.
- CSRF is disabled **only because this phase has no cookie/session authentication
  and exposes stateless JSON endpoints**. Revisit it before adding browser session
  or cookie-based authentication.
- CORS is not configured; the current API is same-origin/stateless. A separate
  browser origin will require an explicit allow-list and CSRF review.
- Passwords are BCrypt-hashed; no plaintext password is logged or returned.
- JWT secrets are environment-only; a missing or too-short secret prevents startup.
- `last_login_at` is updated only after a successful credential + status check.
- No refresh token, password reset, email/SMS verification, login rate limiting
  or account lockout is implemented yet.

## Security baseline

- All paths except the public endpoints above are `authenticated()` by default.
- CSRF is disabled **only because this phase has no cookie/session authentication
  and exposes stateless JSON endpoints**. This must be revisited before adding
  browser session or cookie-based authentication.
- `BCryptPasswordEncoder` is used for registration and login verification.
- Method security is enabled for later use; no fake roles or permissions are
  registered.

## Not implemented

Refresh tokens, logout/revocation lists, password reset, email/SMS verification,
login rate limiting/account lockout, role administration,
dispute adjudication, evidence workflows,
appeals, reexaminations, external notification delivery, a platform-review management
queue and any frontend. PLATFORM_REVIEW currently preserves occupancy and requires future platform processing.

## Reservation cancellation API (stage 2)

Incremental machine-readable contract: `../docs/api/reservation-stage2.openapi.yaml`.
This file covers the six new operations, not 80% of the entire application API.

| Method | Path | Permission / effect |
|---|---|---|
| POST | `/api/reservations/{reservationId}/cancellation-requests` | USER participant, ACCEPTED only; body `{"reason":"..."}` |
| GET | `/api/reservations/{reservationId}/cancellation-requests` | Participant or ADMIN; cancellation history |
| GET | `/api/cancellation-requests/{id}` | Participant or ADMIN; UTC timestamps and deadline |
| POST | `/api/cancellation-requests/{id}/approve` | Other participant; CANCELLED and release occupancy |
| POST | `/api/cancellation-requests/{id}/reject` | Other participant; restore ACCEPTED |
| POST | `/api/cancellation-requests/{id}/withdraw` | Requester before review; restore ACCEPTED |

Resolution requests optionally accept `{"note":"..."}` (up to 1000 characters).
Success responses are the existing `ApiResponse` envelope with a flat cancellation DTO.
Invalid state or a repeated mutation returns 409; repeated requests do not create duplicate effects.
ADMIN read access does not authorize a platform administrator to approve a participant's request.

Creating a cancellation leaves the reservation CANCEL_PENDING and the product occupied.
An IN_APP delivery transaction marks the original notice SENT, inserts SUCCESS, links the
request, creates the exact 48h deadline and schedules the 24h/40h reminders and 48h escalation.
They commit together. Failed or suppressed delivery cannot start a deadline. Read time is irrelevant.
Only the other participant receives reminders. A delayed reminder rechecks the deadline at delivery.
At or after 48h the reservation becomes PLATFORM_REVIEW, the request remains PENDING,
and occupancy remains. A participant action observing an elapsed deadline commits escalation
before returning 409. No automatic consent, release or fault finding occurs.

Existing-row write lock order is product → reservation → cancellation request → deadline →
notification → task. Cancellation sends conservatively take the product/reservation locks too.
Routing lookups are untrusted and associations are rechecked under locks. Multiple existing
notification/task rows are locked in ascending ID order. Inserts of newly generated rows
participate in the same transaction. Delivery verifies the task association, claim token and
unexpired lease before commit; a stale claim rolls back all tentative IN_APP effects.
This mechanism is specific to a local database channel and cannot be reused for EMAIL/SMS.

Resolution suppresses only unsent original/reminder notices. Outcome notices remain deliverable.
Suppression uses FAILED plus a FAILED attempt carrying `SUPPRESSED_*`; it is a control record,
not a channel failure. SENT history is never overwritten. Infrastructure failures consume task
claims but no delivery attempt numbers. On exhaustion the task becomes DEAD and the pending
notification FAILED atomically, with `NOTIFICATION_PROCESSING_EXHAUSTED` audit. No fictitious
`SEND_ATTEMPT_FAILED` or exhaustion attempt is inserted. Existing FAILED/SENT history is preserved.
Missing notification rows retain the bounded stage-1 retry behavior; inconsistent associations
are quarantined as task DEAD with `INVARIANT_FAILURE` and an error log.

The scheduler reconciles DEAD+PENDING notification tasks in separate notification→task transactions,
without resending or modifying SENT. It skips invariant failures and noncanonical duplicate tasks.
Repairs are audited as `NOTIFICATION_RECONCILED_FAILED`; they do not fabricate a delivery attempt.
The schema does not enforce task/notice foreign keys or composite uniqueness. Outbox creates a
single canonical `send-notification:{id}` task; mismatched idempotency associations fail explicitly.

The notification list also accepts `status=FAILED`. It does not expose a full administrator
failure/suppression inspection interface. Dead infrastructure tasks never cancel reservations.
V1–V7 remain frozen and no V8 is introduced.

Stage-2 regression class: `CancellationIntegrationTest` (real MySQL 8.4, no in-memory substitute).
Tests use only the isolated `127.0.0.1:3308/neighbortrade_backend_test` and the six TEST_DB/TEST_FLYWAY
variables plus JWT_SECRET. Do not direct these tests at MySQL80/3306. Fault-injection triggers are
created with the migrator account inside the test database and removed in cleanup.


### 2026-12-04 阶段2实际验证

恢复项目专用 MySQL 8.4.13 / 127.0.0.1:3308 后执行全量 `mvn -o clean test`：
**264项，260通过，4跳过，0失败/错误**。4项跳过均为原有Windows符号链接环境限制。
最后调整结果通知中文文案后，再次执行 `CancellationIntegrationTest`：**39项全部通过**。
包含真实1213死锁重试、1205锁等待超时、领取凭证失效、通知/期限/审计失败回滚和并发竞争。
V1–V7两处共14份文件SHA-256与交接基准一致；未新增V8。测试未连接MySQL80/3306。


## Trade arrangements (reservation stage 3, 2026-12-05)

Contract: `../docs/api/reservation-stage3.openapi.yaml` (five incremental operations).
These operations require a USER who is the reservation buyer or seller. An ADMIN or AUDITOR
role does not by itself authorize reading addresses/contact details. Closed reservation history
remains readable to its participants. Creation, confirmation and rejection require ACCEPTED;
CANCEL_PENDING and PLATFORM_REVIEW freeze writes without erasing consent/history.

| Method | Path | Meaning |
|---|---|---|
| POST | `/api/reservations/{reservationId}/trade-arrangements` | Propose a complete new immutable version |
| GET | `/api/reservations/{reservationId}/trade-arrangements` | Complete history, oldest version first |
| GET | `/api/trade-arrangements/{id}` | Participant-only version detail |
| POST | `/api/trade-arrangements/{id}/confirm` | Confirm this exact version, idempotently |
| POST | `/api/trade-arrangements/{id}/reject` | Reject, or withdraw one's own pending proposal, with a reason |

Create request example:

```json
{
  "expectedLatestVersion": 0,
  "tradeMethod": "IN_PERSON",
  "handoverAt": "2027-01-10T03:00:00Z",
  "handoverLocation": "双方约定的公共交接地点",
  "shippingAddress": null,
  "contactNote": "按双方约定的方式联系",
  "importantTerms": "现场核对物品状况",
  "notes": "请携带包装袋"
}
```

`expectedLatestVersion` is MAX(versionNo) over ALL previous versions, including rejected
versions, and is 0 for the first proposal. Creation is a complete-content request: omitted
optional fields become null. It is not a partial patch. Stale source versions return
TRADE_ARRANGEMENT_VERSION_CONFLICT (409). Writes during a pending proposal or invalid
reservation/version lifecycle return TRADE_ARRANGEMENT_STATE_CONFLICT (409).
The server generates versionNo, createdBy, status and keyChange. Lifecycle flags sent by
clients cannot bypass consent. Blank location/address is invalid for IN_PERSON/MAIL respectively;
OTHER remains a DDL extension point and is not enabled as a new trade method.

Both participants can propose. Only one proposal is outstanding at a time; it must be confirmed
or rejected before another version can be proposed. The proposer can withdraw it through
`reject` with a nonblank reason. Rejection does not modify an existing effective version.
Neither party is auto-confirmed just because they proposed content. Repeated confirmation is
idempotent while the reservation is ACCEPTED; superseded/rejected versions cannot be reactivated.
An identical rejection retry returns the existing result, without overwriting its reason/history.

Material fields are method, time, location, shipping address, contact and important terms.
A change to any one of them requires fresh explicit confirmation by both parties.
New proposals are separate rows, so the old CONFIRMED row remains effective until the new
proposal has both confirmations. Promotion supersedes the old row before activating the new
row, within one transaction, respecting the existing unique confirmed_reservation_id index.
If any audit, outbox or task write fails, all state/consent/version changes roll back.

Only a genuine notes-only change can create an immediately effective non-key version.
The server compares every material field with the effective version; it carries forward the
original bilateral confirmation timestamps and records the separate notes-update event.
It does not manufacture new consent timestamps. Identical content does not create an empty
version. Notes updates are also blocked while another material proposal is pending.

```mermaid
stateDiagram-v2
    [*] --> PENDING_CONFIRMATION: 首版或重要事项变更
    PENDING_CONFIRMATION --> PENDING_CONFIRMATION: 一方确认
    PENDING_CONFIRMATION --> CONFIRMED: 双方确认
    PENDING_CONFIRMATION --> REJECTED: 拒绝或撤回提案
    CONFIRMED --> SUPERSEDED: 另一个版本生效
    note right of PENDING_CONFIRMATION
        新提案是另一条版本记录
        旧生效版本继续有效
    end note
```

Write locks are products -> reservations -> trade_arrangements (existing row IDs ascending).
This shares the parent locks with cancellation, so a race with cancellation cannot bypass the
reservation freeze. Each 1213/1205 retry creates a fresh transaction. History reads use a
read-only transaction and return separate API DTOs with UTC instants, not persistence records.
No completed/SOLD transition, external delivery service or V8 migration is part of this stage.

Notifications use existing IN_APP outbox support with business_type=TRADE_ARRANGEMENT.
Bodies are neutral historical event messages, not an instruction that assumes the proposal
is still pending when delivered. They contain no address/contact/terms content. Audit summaries
contain IDs and version metadata, not private content. Rejection reasons stay in the restricted
version record. APIs use int64 IDs; the later JavaScript client must preserve their precision.

Tests: `TradeArrangementTermsTest` exercises material-change classification and validation;
`TradeArrangementIntegrationTest` uses the isolated MySQL 8.4 test instance for versioning,
consent, security, cancellation integration, lock competition and rollback faults.


Stage-3 verification (2026-12-05): `mvn -o clean test` ran **315 tests, 0 failures,
0 errors, 4 skipped (311 passed)**. The four skips are the pre-existing Windows symbolic-link
assumptions. The new stage-3 tests are **15 unit cases + 36 real-MySQL integration cases, all passed**.
Both migration directories retain the frozen V1–V7 hashes. No V8 was added. The source-comment
and README updates after this run do not change executable behavior.


## Completion and reviews (2026-12-05)

Incremental six-operation contract: `../docs/api/completion-review.openapi.yaml`.

| Method | Path | Permission / effect |
|---|---|---|
| GET | `/api/reservations/{reservationId}/completion-confirmations` | USER participant; readiness, opaque context and current confirmations |
| POST | `/api/reservations/{reservationId}/completion-confirmations` | USER participant; `{"expectedContext":"<value returned by GET>"}` |
| POST | `/api/reservations/{reservationId}/reviews` | USER participant after COMPLETED+SOLD; `{"rating":5,"content":"..."}` |
| GET | `/api/reservations/{reservationId}/reviews` | USER participant; both reviews |
| GET | `/api/my/reviews?direction=RECEIVED&page=0&size=20` | Current USER only; RECEIVED or SENT; size 1–50 |
| GET | `/api/users/{userId}/review-summary` | Public aggregates for an ACTIVE account; no review bodies |

Completion requires ACCEPTED, a CONFIRMED trade arrangement, no outstanding trade proposal,
no pending cancellation and a LISTED product. It does not reuse agreement-confirmation fields:
agreeing to terms is not declaring that handover has completed. The first party leaves the
reservation ACCEPTED and product occupied. Only both current-context receipts allow
COMPLETED + closed_at and product SOLD, together with audit/outbox/tasks in one transaction.
No task auto-completes a transaction. SOLD products cannot be reserved again; resale uses a new product.

GET returns `confirmationContext`, an opaque version guard derived from the effective agreement,
latest proposal version (including rejected versions), and latest cancellation ID. POST echoes
it exactly. New/rejected proposals, notes-only effective replacements and cancellation cycles
invalidate earlier completion receipts. Old receipts remain in history but cannot silently count
for a changed negotiation. On COMPLETION_CONTEXT_CONFLICT, refresh status and require a fresh user
action; never automatically replay an old completion decision using a new context.
CANCEL_PENDING/PLATFORM_REVIEW and closed transactions reject new completion decisions. A completed
transaction retry with its same context and existing bilateral receipts returns the original result.
Repeated same-party confirmation adds no duplicate receipt, notification or final-completion event.

V1–V7 do not contain a completion-confirmation table. This stage implements the documented
transition using append-only audit_logs with action RESERVATION_COMPLETION_CONFIRMED, actor USER,
and JSON summary `{ "schemaVersion": 1, "context": "..." }`. Only the current context and the actual
buyer/seller count. Legacy unversioned/malformed records and unrelated actors cannot become consent.
Parent row locks serialize insert/check; duplicate matching receipts are treated as an invariant
failure. This is an application-enforced transition, not a database unique constraint or a claim
that audit logs are an ideal permanent state table. A dedicated confirmation table requires a
separate approved migration decision before production. No V8 is introduced here.

Writes lock product -> reservation -> agreement rows, sharing the same parent locks with
cancellation and agreement changes. Faults after reservation completion, while marking SOLD,
during audit, or in outbox/task persistence roll back the second receipt and all lifecycle changes.
Readiness/history reads use read-only repeatable-read snapshots so multi-query responses do not
combine states from different commits. Existing bounded 1213/1205 transaction retry is reused.

Reviews use the existing V4 unique (reservation_id, reviewer_id). Only the real buyer and seller
of a COMPLETED reservation whose product is SOLD can review each other. The server derives both
IDs; client actor/recipient fields cannot redirect an evaluation. Ratings are integer JSON tokens
1–5; fractional/string/boolean values are rejected instead of truncated/coerced. Content is optional,
limited to 2000 characters and normalized; blank and null are equivalent. Identical normalized
retries return the original row, and different content/rating returns REVIEW_ALREADY_EXISTS (409).
There is no edit/delete endpoint. Review creation, audit and the recipient's IN_APP notification
commit together. Review text is not copied into audit/notification messages.

Review bodies are restricted to transaction participants and the current user's sent/received
history. No administrator role grants blanket access through these endpoints. Public review-summary
returns only total, rounded SQL AVG and five star-count buckets. The average is null if there are
no valid reviews. Inactive/missing target profiles return 404. Existing reviewer restrictions do not
silently delete valid historical evaluations. Corrupt rows (wrong participants, uncompleted or
unsold transactions, or review time before completion) are excluded from both reads and aggregates.
Malformed existing rows are not silently overwritten by a new POST.

The summary is one indexed aggregate query using users PK and reviews.reviewee_id's existing
index, with reservation/product validity joins. It does not loop through records with per-row
queries, use a fake in-memory data set, or add Redis. No cache is present in this stage; counts are
read from committed data. Performance and production capacity are not claimed from these tests.

Verification: **380 tests, 376 passed, 4 pre-existing Windows symlink skips, 0 failures/errors**
via `mvn -o clean test`. New cases: CompletionIntegrationTest **27**, ReviewIntegrationTest **38**,
all using real isolated MySQL 8.4.13. This includes concurrent confirmation/review/cancellation,
context invalidation, rollback fault injection, real 1205 waits, authentication and SQL aggregate
filters. The new end-to-end service integration starts with a fixture product and exercises actual
reservation creation -> seller acceptance -> terms -> completion -> both reviews; it is not a
browser demonstration or a full product-publication/deployment test. Existing real 1213 regression
also remains passing. Last edits after this run change documentation/package comments only.


## Frontend support (2026-12-05)

`GET /api/my/products?page=0&size=20` lists only the authenticated USER's own products,
including draft/rejected/sold states. Page must be nonnegative; size is 1–50.
The response includes occupancy and an authenticated owner cover preview URL.
The query is paginated and does not issue one query per item.

`GET /api/my/notifications/unread-count` counts only the recipient's SENT unread notifications.
`POST /api/my/notifications/{id}/read` checks ownership and SENT status, preserves the first
read_at, and leaves sent_at, delivery attempts, tasks and cancellation deadlines unchanged.
Unknown/other-recipient notification: 404; not yet delivered: 409.
SYSTEM notifications retain nullable business_id rather than becoming a synthetic zero.

The existing reservation collection now accepts all nine reservation statuses, including
CANCEL_PENDING, PLATFORM_REVIEW, COMPLETED and FORCE_TERMINATED.
Contract: `../docs/api/frontend-support.openapi.yaml`.

Validation: 387 backend tests, 383 passed and 4 existing Windows symlink skips; no failures.
The six new real-MySQL tests exercise ownership, bounds, positive cancellation/completion
filters, read authorization/idempotence, unchanged delivery/deadline facts, undelivered read
rejection and nullable SYSTEM business IDs. The Vue client has 21 passing tests and a
successful strict type check/production build. Browser checks use a separate local development
schema and explicitly labeled sample data. No V1–V7 changes, V8, external delivery channels,
public hosting, or connection to MySQL80/3306 was introduced.

