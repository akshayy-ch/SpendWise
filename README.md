# SpendWise

[![CI](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml/badge.svg)](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml)

SpendWise is a personal finance application for tracking cash across wallets, planning monthly spending, and recording what group members owe after a shared expense. The project focuses on correct balance changes under concurrent requests, reproducible local setup, and regression tests against the same database engine used by the application.

## Capabilities

- Create, archive and reactivate wallets. Record income and expenses, or void eligible expenses while preserving history.
- Use system and personal categories, set overall and category budgets, and receive in-app alerts when expenses cross a budget limit.
- Create groups and manage membership, split an existing expense, and record partial or full settlements. Track outstanding balances and view settlement history.
- Review dashboard spending, budget utilization and recent activity. Search and filter expense and income lists with sorting and pagination.
- Register and sign in with email verification enabled by default. Administrator endpoints support user role management and system category maintenance.

## Stack and engineering

| Area | Implementation |
| --- | --- |
| Backend | Spring Boot 3.5.4, Spring MVC, Spring Data JPA and Hibernate. Maven targets Java 17. Local development and CI use JDK 21. The local container builds on JDK 21 and runs on JRE 21. |
| Frontend | React 19, TypeScript 5.9, Vite 7, React Router 7 and Axios. |
| Persistence | PostgreSQL 18.6 in Compose, Flyway migrations and Hibernate schema validation. |
| Authentication | Spring Security with JWT bearer authentication and SMTP-based email verification. |
| Testing | JUnit, MockMvc, PostgreSQL Testcontainers, JaCoCo, Vitest and React Testing Library. |
| Containerization | Docker BuildKit, Compose and Nginx 1.30. |
| CI | GitHub Actions runs Maven verification and the frontend lint, type, test and build checks. |
| Health and benchmarking | Spring Boot Actuator, k6 and PostgreSQL statement statistics. |

Financial writes use transactions, decimal arithmetic with `BigDecimal`, and pessimistic row locks where balances or shared state can change concurrently. PostgreSQL enforces amount and relationship constraints and maintains audit timestamps. Tests cover rollback, concurrent writes, financial invariants and HTTP contracts. Docker Compose gates startup on service health. Category analytics uses grouped database queries instead of loading shares for every expense.

## Measured improvements

| Historical measurement | Before | After |
| --- | ---: | ---: |
| Backend Docker image, M0.8 | 560.67 MB | 417.68 MB |
| Category analytics SQL statements, M0.10 | 4,363 | 7 |
| Expense creation SQL statements, M0.10 | 8,735 | 22 |
| Category analytics p95, M0.10 | 2,293.10 ms | 12.85 ms |
| Mixed workload p95, M0.10 | 2,118.74 ms | 23.70 ms |
| Mixed workload throughput, M0.10 | 23.29 req/s | 580.54 req/s |

The image sizes are historical M0.8 measurements. The M0.10 results came from a Windows 11 workstation with Docker limited to 12 logical CPUs and 7.46 GiB RAM. The medium synthetic fixture had 5,003 expenses, 5,001 income records, 500 shares and 250 settlements. The mixed result uses five virtual users rotating through 13 read operations. Category p95 is the median across three five-user repeats. Expense creation is a single-request SQL probe. Filtered expense-search p95 increased from 25.76 to 40.04 ms during the faster mixed run. These are short local measurements on a concentrated synthetic dataset. [Method and reproduction](benchmarks/README.md) · [Full results](benchmarks/RESULTS.md)

## Get started

Use Git, Docker Engine with BuildKit, and the Docker Compose plugin. For development and tests, install JDK 21, Node.js 22.18 or newer within Node 22, and npm. The Maven Wrapper provides Maven.

```bash
git clone --branch refactor/spendwise-v2 https://github.com/akshayy-ch/SpendWise.git
cd SpendWise
cp .env.example .env
```

On Windows use `Copy-Item .env.example .env`. Replace `JWT_SECRET` with a Base64-encoded random key of at least 32 bytes. Generate one with `openssl rand -base64 32`, or use PowerShell 7:

```powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

For a local demo with synthetic data and no SMTP, explicitly set `APP_AUTH_EMAIL_VERIFICATION_REQUIRED=false`. With the default verification policy, configure SMTP and a reachable verification URL before registering. Mailtrap sandbox messages must be opened from its captured inbox. Keep `.env` and all credentials out of Git.

```bash
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

Open [http://localhost](http://localhost). Nginx serves the SPA and forwards `/api/` to the backend. Only the frontend is published on loopback. Set `FRONTEND_PORT` and update `APP_VERIFICATION_BASE_URL` if port 80 is occupied. PostgreSQL readiness gates backend startup, Actuator health gates frontend startup, and an HTTP check verifies Nginx is serving the SPA.

Use `docker compose logs db backend frontend` if startup stalls. Check Docker availability, disk space, the host port and JWT key format. Use `docker compose restart backend frontend` for a restart, or repeat the startup command after changing configuration. `docker compose down` preserves the named `postgres_data` volume. Reuse the same Compose project name to reopen its data. `docker compose -p <disposable-project> down --volumes` deletes that project’s database volume and is for verified disposable projects only.

To build images separately, run `docker build -t spendwise-backend:1.0 .` and `docker build -t spendwise-frontend:1.0 frontend`. Run the Maven test suite separately so integration tests can use Docker without granting the image builder access to the Docker socket.

### Development without the application containers

Create a local PostgreSQL database and grant the application role permission to apply Flyway migrations. Set the backend variables below in the shell that launches Maven. A standalone Spring process reads its environment separately from Compose’s root `.env`.

- Windows PowerShell — `.\mvnw.cmd spring-boot:run`
- Linux/macOS — `chmod +x mvnw`, then `./mvnw spring-boot:run`
- In a separate terminal — `cd frontend`, `npm ci`, then `npm run dev`. Open `http://localhost:5173`. Vite proxies `/api` to `http://localhost:8080`.

| Variable | Use |
| --- | --- |
| `DB_URL` | Standalone JDBC URL, for example `jdbc:postgresql://localhost:5432/spendwise_local`. Compose supplies its internal URL. |
| `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` | Local database credentials and generated signing key. |
| `FRONTEND_PORT` | Optional Compose loopback port, default 80. |
| `SPRING_PROFILES_ACTIVE` | Use `dev` for local development or `prod` for deployment. Compose selects `prod`. |
| `APP_VERIFICATION_BASE_URL` | Origin that routes the email verification endpoint to the backend. Required with `prod`. |
| `APP_AUTH_EMAIL_VERIFICATION_REQUIRED` | Defaults to `true`. Disable only for controlled demos. |
| `MAIL_HOST`, `MAIL_PORT`, `MAILTRAP_USERNAME`, `MAILTRAP_PASSWORD` | SMTP endpoint and credentials when verification is enabled. Defaults for host and port target the Mailtrap sandbox. |
| `DEV_SHOW_SQL` | Optional SQL output in the `dev` profile. Off by default. |

### Verify and explore

Run `.\mvnw.cmd -B clean verify` on Windows or `./mvnw -B clean verify` on Linux/macOS. In `frontend/`, run `npm ci`, `npm run lint`, `npm run typecheck`, `npm test` and `npm run build`. Backend tests use disposable PostgreSQL, so Docker must be running. [Test commands, coverage and CI artifacts](docs/testing.md)

For a standalone backend, open [Swagger UI](http://localhost:8080/swagger-ui.html) or [OpenAPI JSON](http://localhost:8080/v3/api-docs). Compose only proxies `/api/`, so these standalone links do not apply to its frontend port. [API conventions and examples](docs/api.md)

## Design documentation

- [Architecture and deployment diagrams](docs/architecture.md)
- [Database relationships, constraints and migrations](docs/database.md)
- [Financial workflows, lock order and accounting semantics](docs/financial-workflows.md)
- [Technical debt and release gates](docs/technical-debt.md)
- [Future AI integration readiness](docs/ai-readiness.md)

## Deployment status

- **Local** — Foundation verification covered health-based Compose startup, routing and database persistence.
- **Hosted** — A Vercel service configuration and Java 17 hosted Dockerfile are present. Current-branch compatibility is unverified.
- **Demo** — Controlled deployments can explicitly bypass email verification for synthetic accounts.
- **Production** — Real-user release requires the deferred security review and hosted validation, plus enabled verification, delivering SMTP and a reachable verification URL. [Deployment details](docs/architecture.md#container-and-hosted-deployment)

## License

The repository does not currently declare a license.
