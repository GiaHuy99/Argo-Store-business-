# AgroStore backend

Spring Boot 3.5 · Java 25 · MySQL 8.4 · Flyway · Testcontainers. This file is the setup guide for a
clean checkout. The module map, rules, endpoints and schema are in [`../Feature_map.md`](../Feature_map.md);
the debt module's technical design is in [`../docs/trd_agrostore_management_system.md`](../docs/trd_agrostore_management_system.md) §5.

## 1. Prerequisites

- **JDK 25** (`java.version` is 25 in `pom.xml`; CI uses 25). The Maven wrapper `./mvnw` is included; no Maven install is needed.
- **Docker with a running daemon.** Needed for two things: the local MySQL (`docker compose`) and **every integration test** (`*IT`), which starts its own MySQL 8.4 container through Testcontainers. On macOS, start Docker Desktop first.
- A MySQL 8.4 server for running the app, either the one from the repository's `docker-compose.yml` or a managed instance.

## 2. Clean-checkout setup

Run every command from the repository root unless a step says otherwise.

**a. Start the local database.**

```sh
docker compose up -d mysql
```

The compose file publishes MySQL on **host port 3307** (not 3306), with database `agrostore` and user `agrostore`. Its password is the `MYSQL_PASSWORD` value in `docker-compose.yml`, which is for local development only.

**b. Create the environment file.** The run steps below read `../.env` from `backend/`, which is the file at the repository root.

```sh
cp .env.example .env
```

Edit `.env` and make these changes:

- `SPRING_DATASOURCE_URL`: the root `.env.example` points at port 3306. Change it to `3307` when you use the compose database, or run your own MySQL on 3306.
- `SPRING_DATASOURCE_PASSWORD`: the password from `docker-compose.yml`.
- `APP_JWT_SECRET` and `APP_REFRESH_TOKEN_PEPPER`: generate them (section 3).
- `ADMIN_USERNAME` and `ADMIN_PASSWORD`: choose them (section 4). Without both, no administrator is created.
- `SAMPLE_USER_PASSWORD` (optional, development only): seeds four sample staff accounts.

`backend/.env.example` lists every key, including the optional ones (rate limits, debt ceilings, demo data). Copy values from it as needed. `.env` files are git-ignored.

**c. Run the backend.** Spring Boot does not read `.env` by itself, so export the file into the shell first:

```sh
cd backend
set -a; . ../.env; set +a
./mvnw spring-boot:run
```

The API listens on `http://localhost:8080`. Check it with `curl http://localhost:8080/api/v1/health`, which answers `{"status":"ok","service":"agrostore-backend"}`.

On first start Flyway applies migrations `V1` … `V14`, and the seeders run. To build the frontend against this backend, see the root `README.md`.

## 3. Mandatory secrets

The application **refuses to start** when a secret is missing, blank, too weak, or equal to a value that was committed to this repository in the past. Failure is loud and names the variable, for example `Refusing to start: APP_JWT_SECRET is not set. Generate one with: openssl rand -base64 32`.

| Variable | Rule | Generate with |
|---|---|---|
| `APP_JWT_SECRET` | Base64, decodes to at least 32 bytes | `openssl rand -base64 32` |
| `APP_REFRESH_TOKEN_PEPPER` | at least 32 characters, must differ from `APP_JWT_SECRET` | `openssl rand -hex 32` |

Two further rules are enforced by value: the two values committed to git before this change are rejected. Do not reuse them, and do not copy them from history. Generate new values for every environment and keep them out of the repository.

Changing either value invalidates existing sessions (JWT) or every refresh token (pepper). Rotation is an owner action; see section 8.

## 4. Accounts

- **Administrator.** Seeded only when both `ADMIN_USERNAME` and `ADMIN_PASSWORD` are set. There is no default administrator and no default password. Generate a password with `openssl rand -base64 24`, store it in a password manager, and change it after the first login.
- **Roles.** `USER`, `ADMIN` and `MANAGER`. `MANAGER` is created at startup by `DataInitializer`, not by a migration.
- **Sample staff.** `nguyenvanan`, `tranthibibinh`, `levancuong` and `phamthidung` are created only when `SAMPLE_USER_PASSWORD` is set. They share that one password. Never set it in production.
- **Self-registration** (`POST /api/auth/register`) is closed by default. `REGISTRATION_OPEN=true` re-opens it; use that only in a throw-away environment.

## 5. Configuration reference

Spring maps environment variables to properties by relaxed binding. The defaults below are the values in `application.properties` and the Java records (`RateLimitProperties`, `DebtLimitsProperties`).

### Required

| Variable | Property | Notes |
|---|---|---|
| `APP_JWT_SECRET` | `app.jwt.secret` | section 3 |
| `APP_REFRESH_TOKEN_PEPPER` | `app.refresh-token.pepper` | section 3 |

### Database

| Variable | Property | Default in `application.properties` |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | `jdbc:mysql://localhost:3306/agrostore?serverTimezone=Asia/Ho_Chi_Minh` |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | `root`. Deployments should use the application's own least-privilege user |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | `12345`. This fallback still exists in the committed file; always override it through the environment |

Hibernate runs with `ddl-auto=validate`: the schema is owned by Flyway, and entities must match it.

### Accounts and registration

| Variable | Property | Default |
|---|---|---|
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` | `app.admin.username` / `app.admin.password` | blank: no administrator seeded |
| `SAMPLE_USER_PASSWORD` | `app.sample-users.password` | blank: no sample staff seeded |
| `REGISTRATION_OPEN` | `app.registration.open` | `false` |

### Tokens, cookies, CORS

| Variable | Property | Default |
|---|---|---|
| `JWT_EXPIRY_MS` | `app.jwt.expiration-ms` | `900000` (15 min) |
| `REFRESH_TOKEN_EXPIRY_MS` | `app.jwt.refresh-expiration-ms` | `604800000` (7 days) |
| `COOKIE_SECURE` | `app.jwt.cookie-secure` | `false` locally. The refresh cookie needs HTTPS in a deployment (`true` in `deploy/.env.example`) |
| `CORS_ALLOWED_ORIGINS` | `cors.allowed-origins` | `http://localhost:3000,http://localhost:5173` |

### Rate limiting

Requests are counted in fixed windows. Forwarded headers (`CF-Connecting-IP`, `X-Forwarded-For`) are believed **only** when the TCP peer is listed in `RATE_LIMIT_TRUSTED_PROXIES`; otherwise the socket address is used, so a client cannot buy a new budget by inventing a header.

| Variable | Property | Default | Meaning |
|---|---|---|---|
| `RATE_LIMIT_TRUSTED_PROXIES` | `agrostore.rate-limit.trusted-proxies` | empty | Plain IPs or CIDR blocks, comma-separated. Empty = trust nothing |
| `RATE_LIMIT_AUTH_PER_MINUTE` | `agrostore.rate-limit.auth-per-minute` | `20` | Per IP on `/api/auth/**` and on anonymous `/api/**` |
| `RATE_LIMIT_AUTHENTICATED_PER_MINUTE` | `agrostore.rate-limit.authenticated-per-minute` | `300` | Per principal on `/api/v1/**` |
| `RATE_LIMIT_EXPENSIVE_PER_MINUTE` | `agrostore.rate-limit.expensive-per-minute` | `10` | Per principal on `/api/v1/debt/reconcile`, `/api/v1/debt/lookup`, the debt statement and the interest-waiver writes |
| `RATE_LIMIT_WINDOW` | `agrostore.rate-limit.window` | `60s` | Window for all counters; also the `Retry-After` |
| `RATE_LIMIT_ENABLED` | `agrostore.rate-limit.enabled` | `true` | Only `false` in a test JVM |

`/api/v1/health` is exempt. The expensive-path list is a property with defaults in `RateLimitProperties`, not an environment variable.

**Topology decides whether the limit means anything.**

- *Direct exposure* (no proxy in front): leave `RATE_LIMIT_TRUSTED_PROXIES` empty.
- *Behind an nginx or load balancer* (as in `deploy/`): list that proxy's address or subnet, and make the proxy **overwrite** `X-Forwarded-For` rather than append to it.
- *Behind Cloudflare*: list Cloudflare's published ranges (<https://www.cloudflare.com/ips/>). Without them every visitor is charged to Cloudflare's address and the whole shop shares one budget.

A wrong value does not fail loudly. Check it after every change of edge.

### Module 3 (debt) ceilings and demo data

| Variable | Property | Default | Meaning |
|---|---|---|---|
| `DEBT_MAX_PAYMENT_AMOUNT` | `agrostore.debt.max-payment-amount` | `500000000.00` | Largest single receipt (VND); above it → 400 `INVALID_PAYMENT_AMOUNT` |
| `DEBT_MAX_STORE_CREDIT` | `agrostore.debt.max-store-credit` | `100000000.00` | Largest store-credit balance one customer may hold (VND) |
| `AGROSTORE_DEMO_DATA` | `agrostore.demo-data` | `false` | Seeds demo farmers, credit sales and an opening balance with accrued interest |

These caps have no variable in `application.properties`; they take their defaults, and can be overridden with the usual relaxed binding (for example `AGROSTORE_DEBT_MAX_STATEMENT_DAYS`): `max-statement-days` 366, `max-statement-lines` 1000, `max-debt-rows` 500, `max-reconcile-rows` 500, `max-all-scope-write-off-customers` 50.

**Demo data is irreversible.** It writes through the real services into the append-only ledger, so it cannot be removed afterwards. Use it only on a throw-away database. It is also `@Profile("!prod")`, so the `prod` profile never seeds it.

## 6. Running the tests

```sh
cd backend
./mvnw test       # unit tests only; no Docker needed
./mvnw verify     # unit tests + integration tests (*IT, via Failsafe); needs a running Docker daemon
```

Run one integration test class:

```sh
./mvnw verify -Dtest=none -Dit.test=DebtApiIT
```

- **Docker is mandatory for `verify`.** The integration tests start MySQL 8.4 through Testcontainers. When no daemon is reachable they **skip silently** (`RequiresDockerCondition`), so a green build can hide missing coverage. Run `docker version` first; CI does, and fails the build if it cannot reach the daemon.
- **No environment is needed.** The Surefire and Failsafe configuration in `pom.xml` supplies throw-away values for the JWT secret and pepper, turns the rate limiters off, and enables demo data for the test JVM.
- **Timezone.** The suite does not depend on the machine's timezone: fixtures take every date from the injected `Clock`. Running with `TZ=Asia/Ho_Chi_Minh` is still a useful check.
- **Last recorded result** (from the review handoff, not re-run for this file): `TZ=Asia/Ho_Chi_Minh ./mvnw verify` on 2026-11-15, Surefire 212 tests and Failsafe 132 ITs, 0 failures, 0 errors, 0 skipped.

## 7. Database and scheduled work

- **Migrations** are in `src/main/resources/db/migration`. `V13` is the debt ledger; `V14` adds the actor columns (`created_by` / `revoked_by`) with a `system` backfill. Never edit an applied migration; the next file is `V15__…sql`.
- **Nightly interest accrual** runs at **00:05 Asia/Ho_Chi_Minh** (`DebtInterestScheduler`), one transaction per customer, as the actor `system:accrual`. It is safe to run twice in a day. There is no HTTP endpoint to trigger it.

## 8. Before the first deployment (owner actions)

These cannot be done in code. Until they are done, the deployment is not safe.

1. **Rotate the two secrets that were committed to git** (the JWT signing secret and the refresh-token pepper), and generate new ones for production. Rotation logs every user out. If the repository was ever shared or pushed publicly, purge the old values from history and treat tokens issued under the old key as forgeable.
2. **Choose the administrator credentials and the database user and password.** Do not use `root`, and do not keep the `12345` fallback.
3. **Decide the edge topology** and set `RATE_LIMIT_TRUSTED_PROXIES` to match it (section 5).
4. **Terminate TLS at the edge** and keep `COOKIE_SECURE=true`.
5. Keep `REGISTRATION_OPEN=false`, `AGROSTORE_DEMO_DATA=false` and `SAMPLE_USER_PASSWORD` unset in production.
6. Customers created before V13 keep `debt_interest_grace_days = 30`. Decide whether to reset them (contract §J Q7).

Deployment details (compose stack, Nginx, Cloudflare) are in the root `README.md` and `deploy/.env.example`.
