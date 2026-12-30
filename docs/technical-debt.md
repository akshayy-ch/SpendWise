# Technical debt and release gates

The local foundation can support further development with synthetic data. A real-user release remains gated by security review and hosted validation.

| Item | Current status and impact | Priority | Local development / real-user release | Future review |
| --- | --- | --- | --- | --- |
| Deferred M0.6B | Resource authorization hardening and other audit follow-up remain open. Current access controls need additional review before handling real financial records. | High | No / blocks release | Resolve documented authorization findings and add policy regression coverage before release. |
| Dependency audit | M0.11 `npm ci` reported six findings (one moderate, four high, one critical). Node 22.17.1 also produced two lint-dependency engine warnings. | High | No with supported Node / release assessment required | Triage applicability using the lockfile and validate targeted upgrades. |
| Hosted compatibility | Vercel configuration exists. Current routing, provider startup limits, verification email and hosted database connectivity remain unverified for this branch. | High | No / blocks hosted release | Validate on an approved non-production target using synthetic data. |
| Browser end-to-end tests | Simulated DOM tests and local API validation cover parts of the flow. Actual browser flows remain unverified. | Medium | No / release validation gap | Cover onboarding and representative financial workflows with a browser. |
| Settlement and split edges | Atomicity, concurrency and common scenarios have tests. Broader split rounding, split-mode edge cases and settlement date combinations remain. | Medium | No / review financial release coverage | Add representative invariant scenarios with PostgreSQL. |
| Cross-period analytics | Category and overall figures can apply reimbursements to different periods. This affects interpretation of historical totals. | Medium | No / disclose and review | Decide and document the desired reporting policy before changing it. |
| SQL wildcard search | Percent and underscore retain SQL LIKE wildcard semantics. Literal search can behave differently from user expectations. | Low | No / no | Decide whether a distinct literal search contract is needed. |
| Deep offset | Large offsets scan and sort more rows in the local plan. Current API uses offset pagination. | Medium | No / no demonstrated blocker | Measure at representative size and reconsider pagination or indexing only with evidence. |
| Token hash index | An ordinary index overlaps the unique constraint’s index. Operational impact of removal is unmeasured. | Low | No / no | Verify usage and storage/write impact before considering a forward migration. |
| Sustained concurrent writes | Short probes verified lock behavior and correctness. Long-running contention, pool pressure and write throughput are unmeasured. | Medium | No / capacity planning gap | Measure sustained writes at fixed arrival rates with synthetic datasets. |
| Mutable image tags | Java, Node, Nginx and PostgreSQL use version tags. Exact image content can change upstream. | Medium | No / release reproducibility review | Record digests or adopt a controlled digest update process. |
| Historical artifacts | The standalone schema dump predates current migrations. Its external usage is unknown. Previously tracked bulk artifacts can still exist in Git history. | Low | No / no | Keep the dump until external usage is ruled out. Preserve Git history. |

## Repository review

The former README’s hosted demo claim, Java 17 local prerequisite and two-migration list were stale. The README now points to dedicated documentation for details shared by local setup and CI. The current tracked tree excludes the local Maven distribution, IDE state, dependency installations, frontend build output, backend reports and raw benchmark results. The Maven Wrapper is the build entry point. Local Compose, the benchmark overlay, standalone Spring profiles and hosted configuration each have distinct consumers. Hosted provider compatibility remains an open validation item. The standalone SQL dump is retained as a historical reference. [Database migration history](database.md#timestamps-and-migrations)
