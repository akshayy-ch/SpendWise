# Testing and CI

## Run locally

Use JDK 21, Docker Engine, Node 22.18 or newer within Node 22, and npm. Run backend verification at the repository root.

```powershell
.\mvnw.cmd -B clean verify
```

```bash
chmod +x mvnw
./mvnw -B clean verify
```

Then verify the frontend from a separate terminal:

```bash
cd frontend
npm ci
npm run lint -- --max-warnings=0
npm run typecheck
npm test
npm run build
```

If Docker-backed tests cannot start, check `docker version` and `docker ps` in the same terminal. Allow time and disk space for the first PostgreSQL and cleanup-image downloads. No standalone database or SMTP credentials are needed for tests.

## What is covered

- JUnit unit tests exercise service rules and exception handling. Spring integration tests use the `postgres:18` Testcontainers image, with Flyway and Hibernate schema validation. Spring Boot’s `@ServiceConnection` supplies container connection details. Compose separately pins PostgreSQL 18.6.
- MockMvc tests cover HTTP validation, paging, financial workflows and analytics with synthetic fixtures. The HTTP category query-count regression uses Hibernate statistics and compares a small and a larger expense fixture.
- Database invariant tests check constraints. Rollback tests verify failed expense creation, void, settlement and registration do not leave partial writes. Concurrency tests use independent transactions to test wallet contention and expense/share/settlement state transitions. Registration tests mock SMTP.
- Vitest and React Testing Library run component tests using a simulated DOM and mocked API. They do not exercise browser layout, real routing infrastructure or end-to-end network behavior.

M0.11 reproduced the foundation baseline of 158 backend and 11 frontend tests (169 total). Backend verification recorded zero failures, errors or skips. The frontend build, type check and zero-warning lint check passed. JaCoCo reports 75.65% instruction coverage, 77.30% line coverage and 60.42% branch coverage. Service line coverage is 83.57%, and `AnalyticsService` line coverage is 91.16%. Important gaps include split rounding and edge cases across modes, settlement date combinations, browser end-to-end coverage, and deferred authorization regression work. [Technical debt register](technical-debt.md)

## CI and reports

The [workflow](../.github/workflows/ci.yml) runs backend verification and frontend checks in separate Ubuntu jobs for pushes and pull requests targeting `main` or `refactor/spendwise-v2`, and for manual dispatch. The backend uses Temurin 21 and the Maven Wrapper. The frontend uses Node 22 and the npm lockfile. The local lint command above additionally enforces zero warnings, matching the M0.11 verification.

- HTML coverage — `target/site/jacoco/index.html`
- XML coverage — `target/site/jacoco/jacoco.xml`
- Surefire outputs — `target/surefire-reports/`

Open the workflow run in GitHub Actions and download the `backend-reports` artifact. Available reports are uploaded even if a test fails. A failure before Maven’s verify phase can prevent coverage report generation. Coverage is measured without a CI threshold.
