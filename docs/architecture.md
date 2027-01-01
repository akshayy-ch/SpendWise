# Architecture

## System context

```mermaid
flowchart LR
    User[User browser] -->|Loads compiled React SPA| Nginx[Nginx]
    User -->|React sends API requests| Nginx
    Nginx -->|Proxies /api requests| API[Spring Boot REST API]
    API -->|JPA and JDBC| DB[(PostgreSQL)]
    API -->|Verification email when enabled| SMTP[Configured SMTP provider]
    SMTP -->|Verification link| User
```

Vite builds the frontend assets. During standalone development its dev server proxies API requests in place of Nginx. Spring Boot owns validation, resource permissions, monetary calculations and transactions. PostgreSQL stores financial records, users, verification state and in-app notifications. The configured SMTP provider delivers verification messages when verification is enabled.

## Backend layers

```mermaid
flowchart TD
    Request[HTTP request] --> Security[Spring Security and JWT filter]
    Security --> Controllers[Controllers and request DTO validation]
    Controllers --> Services[Services and transaction boundaries]
    Services --> Repositories[Spring Data repositories and queries]
    Repositories --> Hibernate[Hibernate and JDBC]
    Hibernate --> Postgres[(PostgreSQL)]
    Services --> Mail[Email service]
    Mail --> SMTP[SMTP provider]
    Flyway[Flyway startup migrations] --> Postgres
    Actuator[Actuator health endpoint] --> Postgres
```

The JWT filter loads the account for authenticated requests. Login uses Spring Security’s DAO authentication provider and password encoder. Administrative controller methods enforce role restrictions, and services enforce resource ownership or group-member rules where implemented. Controllers pass validated request DTOs to services, which use repositories and map records to response DTOs. Flyway runs at startup, then Hibernate validates mappings against the migrated schema. [Deferred authorization review](technical-debt.md)

## Container and hosted deployment

```mermaid
flowchart LR
    Browser -->|Loopback frontend port| Nginx
    subgraph Compose[Local Docker Compose project]
        Nginx[Nginx and compiled SPA] -->|API proxy to backend port 8080| Backend[Spring Boot backend]
        Backend -->|JDBC to db port 5432| Database[(PostgreSQL 18.6)]
        Database --> Volume[(postgres_data volume)]
        Backend -. waits for PostgreSQL readiness .-> Database
        Nginx -. waits for Actuator health .-> Backend
    end
```

Only Nginx publishes a host port. It falls back to the SPA for frontend routes. PostgreSQL uses `pg_isready`, the backend checks `/actuator/health`, and the frontend checks HTTP availability. Compose health dependencies gate initial startup. The restart policy handles exited containers. Mail health is disabled, so the backend health check does not confirm email delivery. The database uses a named volume mounted at `/var/lib/postgresql` that survives ordinary shutdown and recreation.

The local image uses Temurin 21 for build and runtime. The frontend image builds with Node 22 and serves assets through Nginx 1.30. Version tags permit upstream patch changes. Maven targets Java 17. [Backend Dockerfile](../Dockerfile) · [Frontend Dockerfile](../frontend/Dockerfile)

The Vercel configuration declares a rewrite for `/api/` to a separate backend service before the frontend catch-all. The separate hosted Dockerfile uses Java 17 and reads the platform’s `PORT`. Hosted services require a supplied JDBC endpoint and their own readiness and storage configuration. Hosted startup, routing and SMTP are unverified for this branch. [Vercel configuration](../vercel.json) · [Hosted Dockerfile](../Dockerfile.vercel)

Verification is required by default. A controlled demo can explicitly opt out of email verification. Real-user operation needs verification enabled, a reachable verification base URL and working SMTP. See the [environment setup](../README.md#local-installation-and-execution) and [release gates](technical-debt.md).
