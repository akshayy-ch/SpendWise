# SpendWise

SpendWise is a full-stack personal finance management application for
tracking expenses, income, wallets, budgets, and shared group expenses.

**Live demo:** https://spendwise-ten-chi.vercel.app/\
**Repository:** https://github.com/akshayy-ch/SpendWise

## Features

-   JWT-based registration and authentication
-   Wallet management and balance tracking
-   Expense and income tracking
-   System and custom categories
-   Overall and category budgets
-   Groups, shared expenses, and settlements
-   Dashboard analytics for spending and outstanding balances
-   Pagination, sorting, filtering, and expense search
-   In-app notifications
-   Role-protected administrative endpoints
-   OpenAPI/Swagger documentation
-   Database schema versioning with Flyway

Expenses use status/history semantics rather than physical deletion.
Financial changes are handled by the backend to help preserve balance
consistency.

## Tech Stack

**Backend** - Java 17 - Spring Boot 3.5.4 - Spring Web, Spring Data JPA,
Hibernate - Spring Security and JWT - PostgreSQL - Flyway -
springdoc-openapi / Swagger UI - Spring Boot Actuator

**Frontend** - React 19 - TypeScript - Vite - React Router - Axios

**Deployment and tooling** - Docker and Docker Compose - Nginx - Vercel
for application deployment - Neon for hosted PostgreSQL

## Architecture

The React frontend communicates with the Spring Boot REST API. The
backend handles authentication, authorization, validation, financial
calculations, and transactional updates. PostgreSQL stores application
data, and Flyway manages schema migrations.

For local Docker development, Docker Compose can run the frontend,
backend, and PostgreSQL services together.

## Run Locally

### Prerequisites

-   Java 17
-   Node.js and npm
-   PostgreSQL, or Docker with Docker Compose

### Option 1: Docker Compose

Copy the example environment file in the repository root:

``` bash
cp .env.example .env
```

In PowerShell, use `Copy-Item .env.example .env`. Replace
`JWT_SECRET` with a Base64-encoded random key containing at least 32
bytes. Generate one with `openssl rand -base64 32`, or in PowerShell
with:

``` powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

The database values in the example are for local use. Registration requires
email verification by default. Configure an SMTP provider before registering,
or explicitly set `APP_AUTH_EMAIL_VERIFICATION_REQUIRED=false` in `.env` for
a controlled local demo. A Mailtrap sandbox captures messages in its inbox
instead of delivering them to registrants.

Then run this command from the repository root:

``` bash
docker compose up --build
```

Use Docker Engine with BuildKit and Docker Compose v2. Compose serves the
SPA at `http://localhost` by default, with only the frontend published
on the loopback interface. Set `FRONTEND_PORT` in `.env` if port 80 is
in use, and update `APP_VERIFICATION_BASE_URL` to the matching origin.
Nginx proxies `/api/` to `backend:8080`, and the backend connects to
`db:5432` on the project network. PostgreSQL and Actuator have no host
port mappings.

``` bash
docker compose config --quiet
docker compose build
docker compose up -d --wait
docker compose ps
```

To build images separately from Compose, run these commands from the
repository root:

``` bash
docker build -t spendwise-backend:1.0 .
docker build -t spendwise-frontend:1.0 frontend
```

PostgreSQL must accept TCP connections before the backend starts. The
backend must pass `/actuator/health` after Flyway and Hibernate startup
before Nginx starts. Nginx checks that it can serve the SPA over HTTP.
Compose's health checks gate initial startup. The `unless-stopped`
policy restarts exited containers unless explicitly stopped. An
unhealthy status alone does not trigger a restart.

Use `docker compose restart backend frontend` to restart application
containers. Use `docker compose up -d --build --wait` after changing
Dockerfiles or environment settings so Compose can recreate services.
Use `docker compose down` for shutdown. It preserves the project's
`postgres_data` named volume mounted at `/var/lib/postgresql`, the
PostgreSQL 18 parent data directory. Keep the same Compose project name
to reuse that volume. Use `docker compose -p <disposable-project> down
--volumes` only for a verified disposable project. That command deletes
the project's database data.

If startup stalls, inspect `docker compose ps` and `docker compose
logs db backend frontend`. Check the local environment, JWT key format,
available host port, and free Docker disk space. Avoid printing the
resolved Compose configuration when it contains credentials. For local
smoke tests without SMTP, explicitly opt into demo mode in a disposable
environment, as described below.

The local backend uses Temurin 21 with separate JDK and Alpine JRE
images. The Maven Wrapper selects Maven and BuildKit retains its
download cache between builds. The frontend uses Node.js 22 on Alpine
3.23 and serves the compiled bundle with Nginx 1.30 on Alpine. PostgreSQL
is pinned to 18.6 on Debian Trixie. These are version tags, not immutable
digests. Java, Node, and Nginx tags permit patch updates within the chosen
version lines. Record the resolved digests when exact rebuilds are
required. Run Maven verification separately from image packaging so
Testcontainers can use Docker without giving the image builder a Docker
socket. CI runs these tests before any release decision.

### Hosted deployment

Vercel uses separate frontend and backend services. `Dockerfile.vercel`
keeps its Java 17 build and runtime, which match the Maven release target,
and reads the platform's `PORT` (default 80). Vercel rewrites `/api/`
requests to its backend service before the frontend catch-all. The
Compose hostname `backend` is internal to the local Docker network.
Hosted operation assumes the platform routes API requests directly to the
backend. It does not use the local PostgreSQL volume or Compose health
dependencies.

Configure the hosted backend's JDBC URL, database credentials, JWT signing
key, `SPRING_PROFILES_ACTIVE=prod`, and public verification base URL.
Configure SMTP for real accounts. The bypass requires explicit opt-in and
is reserved for controlled demos. Hosted routing, startup limits, and
provider behavior require platform validation. Production deployment is
outside this milestone.

### Option 2: Run the backend and frontend separately

1.  Configure a PostgreSQL database and the backend environment
    variables listed below.

2.  From the repository root, start the backend.

    **Windows PowerShell**

    ``` powershell
    .\mvnw.cmd spring-boot:run
    ```

    **macOS/Linux**

    ``` bash
    ./mvnw spring-boot:run
    ```

3.  In a separate terminal, start the frontend:

    ``` bash
    cd frontend
    npm install
    npm run dev
    ```

The Vite development configuration proxies `/api` requests to
`http://localhost:8080`.

> Local setup may require adjusting database settings and the frontend
> proxy to match your environment.

## Environment Variables

| Variable | When to set it |
| --- | --- |
| `DB_URL` | Required for a standalone backend. Compose supplies the JDBC URL using the `db` service. |
| `FRONTEND_PORT` | Optional local Compose loopback port. Defaults to `80`. |
| `DB_USERNAME`, `DB_PASSWORD` | Required database credentials. |
| `JWT_SECRET` | Required Base64-encoded signing key containing at least 32 random bytes. |
| `SPRING_PROFILES_ACTIVE` | Set to `prod` for production or `dev` for development. Compose uses `prod`. |
| `APP_VERIFICATION_BASE_URL` | Required with `prod`. Set to the public HTTPS origin that routes `/api/v1/auth/verify-email` to the backend. The standalone default is `http://localhost:8080`; the Compose template uses `http://localhost`. |
| `APP_AUTH_EMAIL_VERIFICATION_REQUIRED` | Optional. Defaults to `true`. Set to `false` only for a controlled demo. |
| `MAIL_HOST`, `MAIL_PORT` | Set to your SMTP provider for production verification. Defaults target the Mailtrap sandbox on port 2525. |
| `MAILTRAP_USERNAME`, `MAILTRAP_PASSWORD` | SMTP credentials for the configured provider. They can be left blank for a demo that bypasses verification. |
| `DEV_SHOW_SQL` | Optional. Set to `true` with the `dev` profile to print SQL. SQL printing defaults to off. |

With verification enabled, registration creates an unverified account and sends a
link that expires after 30 minutes. Open the link before signing in. If email
sending fails during registration, the account and token are rolled back.
Production deployments must configure a reachable verification URL and SMTP
that delivers to registrants. Set the provider credentials in the backend
environment before deployment.

The `test` profile uses disposable Testcontainers PostgreSQL. Authentication
integration tests mock the mail sender and exercise both verification modes
without SMTP credentials.

Never commit `.env` files, database credentials, JWT secrets, mail
credentials, access tokens, or credential-bearing connection strings.

## Database Migrations

Flyway manages the database schema:

-   `V1__initial_schema.sql` creates the initial schema, constraints,
    indexes, and triggers.
-   `V2__seed_system_categories.sql` seeds the system categories.

The application uses Hibernate schema validation rather than relying on
Hibernate to create or update the production schema.

## API Documentation and Health

OpenAPI/Swagger UI is integrated for API exploration. The backend also
exposes an Actuator health endpoint at `/actuator/health`; whether it is
reachable publicly depends on deployment routing.

## Testing and Build

See the [local performance benchmark](benchmarks/README.md) for synthetic dataset setup, reproducible API and SQL measurements, and the M0.10 results.

[![CI](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml/badge.svg)](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml)

CI runs backend verification and frontend lint, type checking, component tests, and build in
parallel on pushes and pull requests for `main` and `refactor/spendwise-v2`.
It can also be started manually from the Actions tab.

Use JDK 21 to match CI (the backend still targets Java 17), Docker Engine, and
Node.js 22 LTS (22.18 or newer) with npm to run the same checks locally.
Spring integration tests use disposable PostgreSQL 18 Testcontainers; they
do not use external database credentials or a locally installed PostgreSQL
server. The first run may take longer while Docker downloads PostgreSQL and
the Testcontainers cleanup image. Flyway initializes the container database
and Hibernate validates the migrated schema.

If tests cannot connect to Docker, check `docker version` and
`docker ps` from the same terminal, then start Docker Desktop and wait for
the Engine to become ready. If image startup fails, check Docker Hub access
and available disk space, then retry after the image download completes.

**Windows PowerShell**

``` powershell
.\mvnw.cmd -B clean verify
```

**macOS/Linux**

``` bash
chmod +x mvnw
./mvnw -B clean verify
```

JaCoCo writes HTML to `target/site/jacoco/index.html` and XML to
`target/site/jacoco/jacoco.xml`. Surefire writes test results to
`target/surefire-reports/`. In GitHub, open **Actions → CI → the run → Artifacts**,
download `backend-reports`, and extract it before opening the HTML report.
Surefire output is uploaded when available after failures. Coverage is generated
in Maven's verify phase, so a test failure can prevent coverage generation.

Verify the frontend:

``` bash
cd frontend
npm ci
npm run lint
npm run typecheck
npm test
npm run build
```

Frontend tests use Vitest and React Testing Library with a simulated DOM
and mocked API responses. They exercise page interactions without starting
the backend. Backend HTTP integration tests use MockMvc, synthetic test
accounts, and the same disposable PostgreSQL Testcontainers configuration
as the service and concurrency tests.

### Timestamp ownership and analytics

Flyway V3 attaches the existing PostgreSQL timestamp trigger to the ten
tables that had an `updated_at` column without a trigger. PostgreSQL sets
initial timestamps through defaults and maintains `updated_at` on updates.
The trigger uses transaction start time, so multiple updates in one
transaction can share a timestamp. V3 preserves existing values and does
not backfill historical timestamps. JPA does not write these columns.

Expense title and income source search use case-insensitive SQL substring
patterns. The `%` and `_` characters retain their SQL wildcard meaning.
Date filters on both lists include the endpoints. Monthly spending and
budget figures account for settlements, while recent activity is a
separate seven-day event feed. Category budget spending subtracts the
settled portion of in-period expenses, and can differ from the overall
budget total when settlements fall in a different period. No new
income-total, net-position, or wallet analytics endpoint was added.

The frontend dependency audit still reports six advisories across the
installed dependency tree. Dependency remediation remains part of the
deferred security work. Use the documented Node.js minimum for frontend
checks, since older Node 22 patch releases can produce engine warnings
from lint dependencies.

## Demo Notes

For a controlled public portfolio demo, explicitly set
`APP_AUTH_EMAIL_VERIFICATION_REQUIRED=false` in the backend deployment
environment. New demo accounts can sign in immediately without a verification
token or email. **Never enable this bypass for real financial accounts.**
Changing the setting does not change verification flags on existing accounts.

The hosted demo may sometimes experience slower API responses. The cause
has not been confirmed. Avoid repeatedly resubmitting a financial action
when a request appears delayed; verify whether the original action
succeeded first.

Use the demo for evaluation and portfolio demonstrations rather than
storing sensitive real-world financial records.

## Project Status

The current project scope is complete and deployed. The repository
contains the backend, frontend, database migrations, container
configuration, and deployment setup.

## License

No license has been specified. All rights are reserved by default unless
a license is added to the repository.
