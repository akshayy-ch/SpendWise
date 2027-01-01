# SpendWise

[![CI on refactor/spendwise-v2](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml/badge.svg?branch=refactor%2Fspendwise-v2)](https://github.com/akshayy-ch/SpendWise/actions/workflows/ci.yml?query=branch%3Arefactor%2Fspendwise-v2)

## Project overview

SpendWise is a personal finance and expense-sharing application. Its Spring Boot backend tracks wallet balances, monthly budgets, and what group members owe after shared expenses. The project focuses on transactional correctness under concurrent requests and measurable database performance.

## Implemented features

- Record income and expenses, archive or reactivate wallets, and void eligible expenses while preserving their history.
- Use system and personal categories, set overall and category budgets, and receive in-app alerts when spending crosses a budget limit.
- Manage group membership, split expenses, and record partial or full settlements. View outstanding balances and settlement history.
- View spending analytics, budget utilization, and recent activity. Filter and paginate income and expense lists.
- Register and sign in with email verification enabled by default. Administrators can manage user roles and system categories.

## Architecture

A React single-page application calls the Spring Boot REST API. Nginx serves the frontend and proxies `/api/` in Docker Compose. Spring Boot owns authentication, financial validation, and transaction boundaries. PostgreSQL stores application data, Flyway applies migrations, and Hibernate validates the schema at startup. An SMTP provider delivers verification emails. [Architecture diagrams](docs/architecture.md)

## Technology stack

| Area | Technologies |
| --- | --- |
| Backend | Spring Boot 3.5.4, Spring MVC, Spring Security with JWT, Spring Data JPA, Hibernate, Maven Wrapper |
| Java | JDK 21 for development and CI, JRE 21 in local Compose, Java 17 compilation target |
| Frontend | React 19, TypeScript 5.9, Vite 7, React Router 7, Axios |
| Database | PostgreSQL 18.6 in Compose, Flyway |
| Tooling | Docker BuildKit, Docker Compose, Nginx, Spring Boot Actuator, GitHub Actions, k6 |

## Engineering highlights

- Financial writes combine balance changes, ledger records, and applicable in-app notifications in a single transaction. Monetary calculations use `BigDecimal`, and PostgreSQL enforces amount and relationship constraints.
- Pessimistic row locks and a consistent lock order protect conflicting wallet, expense, and share updates. Integration tests verify rollback, concurrency, and accounting invariants on PostgreSQL.
- Category analytics uses grouped SQL for expenses, reimbursements, and paid settlements. A regression test checks that statement counts stay constant as the expense fixture grows.
- Compose waits for PostgreSQL readiness and backend health before bringing up the frontend.

## Measured performance improvements

| Metric | Before | After |
| --- | ---: | ---: |
| Category analytics SQL statements (M0.10) | 4,363 | 7 |
| Expense creation SQL statements (M0.10) | 8,735 | 22 |
| Category analytics p95 latency (M0.10) | 2,293.10 ms | 12.85 ms |
| Backend Docker image size (M0.8, 25.5% reduction) | 560.67 MB | 417.68 MB |

M0.10 used a short local benchmark on Windows 11 with Docker limited to 12 logical CPUs and 7.46 GiB RAM. The medium synthetic fixture had 5,003 expenses, 5,001 income records, 500 shares, and 250 settlements. SQL counts include authentication and come from single-request probes. The category p95 figures are medians across three category-only runs per build, each with five virtual users. Each baseline category run completed 20 requests. Filtered expense-search p95 rose from 25.76 ms to 40.04 ms in the faster mixed workload. The M0.8 image figures are historical. Production capacity and sustained write throughput remain unmeasured. [Benchmark method](benchmarks/README.md) · [Detailed results](benchmarks/RESULTS.md)

## Testing and CI

The M0.11 baseline recorded **158 passing backend tests**, **11 passing frontend tests**, **77.30% backend line coverage**, and **60.42% backend branch coverage**. Backend tests use JUnit, MockMvc, PostgreSQL Testcontainers, and JaCoCo. Frontend component tests use Vitest and React Testing Library with a simulated DOM.

GitHub Actions runs Maven verification and frontend lint, type checking, tests, and build in separate jobs. The backend job uploads Surefire and JaCoCo reports. Local backend verification requires Docker. Run the Maven Wrapper with `-B clean verify` from the root and the frontend checks from `frontend/`. [Test commands and reports](docs/testing.md) · [CI workflow](.github/workflows/ci.yml)

## Local installation and execution

Install Git, Docker with BuildKit, and the Docker Compose plugin. For standalone development and tests, use JDK 21 and Node.js 22.18 or later within Node 22, with npm.

```bash
git clone --branch refactor/spendwise-v2 https://github.com/akshayy-ch/SpendWise.git
cd SpendWise
cp .env.example .env
```

On Windows, use `Copy-Item .env.example .env`. Set local database credentials in `.env` and replace `JWT_SECRET` with a Base64-encoded random key of at least 32 bytes. Use `openssl rand -base64 32` or run this in PowerShell 7.

```powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

Compose selects the `prod` profile and requires `APP_VERIFICATION_BASE_URL`. To register with the default verification policy, configure SMTP and use a verification URL reachable from your browser. With the default Mailtrap sandbox host, open the link from the captured inbox. For a synthetic local demo without SMTP, set `APP_AUTH_EMAIL_VERIFICATION_REQUIRED=false` explicitly. Keep `.env` out of Git. [Environment template](.env.example)

```bash
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

Open [http://localhost](http://localhost). Only the frontend publishes a host port, bound to loopback. If port 80 is occupied, update `FRONTEND_PORT` and `APP_VERIFICATION_BASE_URL` together. Use `docker compose logs db backend frontend` to inspect startup. Re-run the startup command after changing configuration. `docker compose down` preserves the named `postgres_data` volume for the same Compose project.

### Standalone development

Create a local PostgreSQL database and give the application role permission to apply Flyway migrations. Set `DB_URL` (for example `jdbc:postgresql://localhost:5432/spendwise_local`), `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET` in the backend process environment. Set `SPRING_PROFILES_ACTIVE=dev` to use the development profile. Export any email verification settings you need in the same shell. In the dev profile, `DEV_SHOW_SQL=true` enables SQL logging.

- Windows PowerShell runs `.\mvnw.cmd spring-boot:run` from the repository root.
- Linux and macOS run `chmod +x mvnw` followed by `./mvnw spring-boot:run` from the repository root.
- In a separate terminal, run `cd frontend`, `npm ci`, and `npm run dev`. Open [http://localhost:5173](http://localhost:5173). Vite proxies API calls to the backend on port 8080.

The standalone backend exposes [Swagger UI](http://localhost:8080/swagger-ui.html) and [OpenAPI JSON](http://localhost:8080/v3/api-docs).

## Documentation links

- [Architecture and deployment configuration](docs/architecture.md)
- [Database relationships, constraints, and migrations](docs/database.md)
- [Financial workflows, lock order, and accounting semantics](docs/financial-workflows.md)
- [API conventions and examples](docs/api.md)
- [Testing and CI](docs/testing.md)
- [Benchmark reproduction and results](benchmarks/README.md)
- [Technical debt and release gates](docs/technical-debt.md)
- [Receipt scanning feasibility proposal](docs/ai-readiness.md)

## Current limitations

- Real-user release requires the deferred security review and authorization regression coverage. Current-branch hosted compatibility remains unverified.
- Browser end-to-end tests and sustained concurrent-write benchmarks are still outstanding.
- Category and overall spending can attribute reimbursements to different periods. Some split rounding and settlement date combinations still need test coverage.
- AI development has yet to start. Receipt scanning is the primary feasibility candidate.
- The repository currently declares no license.
