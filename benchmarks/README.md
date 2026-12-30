# Local performance benchmark

Run from the repository root with PowerShell 7, Docker Engine and the Docker Compose plugin. The runner builds its workload around an existing local backend image and runs k6 1.0.0 in Docker. It uses PostgreSQL 18.6 and the normal Flyway migrations.

```powershell
docker build --tag spendwise-m010:optimized .
.\benchmarks\run.ps1 -Image spendwise-m010:optimized -Label optimized
.\benchmarks\run.ps1 -Image spendwise-m010:optimized -Label optimized-lock -LockProbe
```

For the original baseline, build the same Dockerfile from a separate checkout or an extracted Git archive of commit `764b435`, tag it `spendwise-m010:baseline`, then run the same commands from this directory with that image and distinct labels. Use the same `-SmallRows`, `-MediumRows` and `-Seconds` options for both runs. Defaults are 500, 5,000 and 8. Leave the machine idle during timed runs.

The runner generates temporary credentials, registers two synthetic accounts using local demo verification settings, and creates a uniquely named Compose project with its own PostgreSQL volume. The backend has an ephemeral loopback port. The workload stays on the Compose network. The runner verifies that project resources disappear after its final teardown. If execution is interrupted before cleanup, check the exact project name under `benchmarks/results/` and remove only that project's resources. Use `docker compose -p <exact-benchmark-project> down --volumes` with the same Compose files and benchmark environment. Keep development volumes.

## Dataset and workload

| Records at measurement start | Small | Medium |
| --- | ---: | ---: |
| Expenses | 500 | 5,003 |
| Income | 501 | 5,001 |
| Shares | 50 | 500 |
| Settlements | 25 | 250 |
| Notifications | 25 | 250 |

Each dataset has two users, two wallets, ten system categories, two budgets and one group. The extra three medium expenses are voided audit records from the small write probes. SQL seeding uses deterministic keys and dates within the UTC benchmark month. It bypasses application financial write paths, notification generation and locks. The runner independently checks owner and debtor cash, share reconciliation, and monthly and category spending. Subsequent API probes exercise debit and reversal, income, partial and final settlement, and state persisted after container recreation.

Each dataset gets a five-second warmup with one virtual user. The measured mix cycles through 13 authenticated reads with one outstanding request per virtual user. It covers wallets, expenses, income, two searches, expense offsets, three analytics views, groups, outstanding debt, settlement history and notifications. The small dataset runs once at one virtual user. The medium mix runs once each at one, five and ten, followed by three category-only runs at five. The runner also repeats the expense creation and void probe three times per dataset. The default timed read window is eight seconds, with warm-up and in-flight completion handled separately by k6. The short, closed-loop tests measure local behavior at different achieved request rates. Cold startup, sustained throughput and production capacity require separate measurements.

PostgreSQL statistics are refreshed before plan capture. SQL counts reset `pg_stat_statements` around single API requests and include the authentication lookup. SQL execution time is summed across statements and excludes application and network time. The recorded query plans are representative SQL probes, including the grouped queries on both snapshots. The lock probe observes a separate transaction holding the wallet row before submitting a debit and reports the lock statement elapsed time, which includes the intentional wait. HTTP write timings include authentication and response overhead.

The Compose overlay enables PostgreSQL statement statistics and authenticated Actuator metrics only for the disposable backend. Docker and Actuator samples are written alongside k6 JSON, plans, row counts and SQL probes under ignored `benchmarks/results/`. No credentials or tokens are needed in repository files. See the [measured results](RESULTS.md).
