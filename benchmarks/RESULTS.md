# M0.10 local results

Windows 11 amd64, Temurin 21.0.13.1, Docker 29.8.1, Compose 5.5.1, PostgreSQL 18.6 and k6 1.0.0. The host had 12 logical CPUs and 15.4 GiB RAM. Docker could use 12 CPUs and 7.46 GiB RAM. No individual container limits were applied. Both snapshots used the same seed and configuration. The baseline came from commit `764b435`.

## API measurements

Latency is median / p95 / p99 in milliseconds. Throughput is requests per second (RPS). Every row had zero failed requests and a 0% HTTP error rate.

| Scenario | Baseline latency | RPS | Successes | Optimized latency | RPS | Successes |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small mix, 1 VU | 6.17 / 140.71 / 194.87 | 49.23 | 398 | 5.25 / 10.43 / 14.64 | 165.11 | 1,321 |
| Medium mix, 1 VU | 6.22 / 1,408.60 / 1,520.89 | 8.07 | 73 | 4.32 / 11.16 / 15.42 | 185.77 | 1,487 |
| Medium mix, 5 VUs | 9.00 / 2,118.74 / 2,550.10 | 23.29 | 225 | 5.97 / 23.70 / 37.54 | 580.54 | 4,647 |
| Medium mix, 10 VUs | 13.12 / 3,185.90 / 3,333.91 | 31.45 | 321 | 9.56 / 44.39 / 70.71 | 682.57 | 5,474 |
| Medium categories, 5 VUs, run 1 | 2,107.59 / 2,136.14 / 2,139.14 | 2.38 | 20 | 21.22 / 51.00 / 93.19 | 194.41 | 1,557 |
| Medium categories, 5 VUs, run 2 | 2,096.08 / 2,293.10 / 2,295.43 | 2.33 | 20 | 8.35 / 12.33 / 16.76 | 550.75 | 4,410 |
| Medium categories, 5 VUs, run 3 | 2,098.19 / 2,397.44 / 2,397.47 | 2.32 | 20 | 8.13 / 12.85 / 18.84 | 557.27 | 4,460 |

Medium mixed 5-VU p95 dropped by 2,095.04 ms (98.9%), with 557.25 more RPS. Across the three category-only repeats, the median p95 per build dropped from 2,293.10 to 12.85 ms (99.4%). Median throughput rose from 2.33 to 550.75 RPS. The first optimized category run was slower than its two repeats, so the table retains all three. Baseline category-only tails are based on 20 responses per run.

### Medium read mix at 5 VUs by endpoint

| Operation | Baseline median / p95 / p99 (ms) | Optimized median / p95 / p99 (ms) |
| --- | ---: | ---: |
| Wallets | 4.35 / 6.68 / 7.79 | 2.77 / 4.71 / 8.92 |
| Expenses | 7.61 / 10.75 / 14.02 | 5.01 / 7.53 / 12.96 |
| Income | 7.84 / 11.03 / 13.16 | 5.15 / 7.73 / 10.89 |
| Filtered expense search | 22.46 / 25.76 / 26.70 | 26.86 / 40.04 / 48.33 |
| Income search | 26.60 / 29.79 / 31.30 | 7.91 / 25.16 / 31.16 |
| Expense offset 4,000 | 17.07 / 32.75 / 33.52 | 12.02 / 17.82 / 26.44 |
| Monthly spending | 8.57 / 12.94 / 13.39 | 6.54 / 9.60 / 12.97 |
| Category spending | 2,266.55 / 2,558.90 / 2,566.16 | 11.19 / 16.02 / 19.84 |
| Budget remaining | 9.33 / 13.82 / 14.52 | 7.45 / 11.49 / 16.73 |
| Groups | 6.24 / 8.88 / 9.01 | 3.63 / 5.64 / 7.39 |
| Outstanding debt | 5.76 / 6.42 / 6.70 | 4.77 / 7.04 / 12.21 |
| Settlements | 8.98 / 11.77 / 11.94 | 5.63 / 9.29 / 14.37 |
| Notifications | 5.75 / 7.05 / 7.07 | 3.54 / 5.74 / 10.36 |

The faster category route allows much higher request rates in the closed-loop mix. Filtered expense search and several other tails increased at that higher rate. Their query implementations were unchanged. A fixed-arrival-rate follow-up would separate load effects from endpoint changes.

## SQL and financial writes

| Probe | Baseline statements | Optimized statements | Baseline PostgreSQL execution ms | Optimized PostgreSQL execution ms |
| --- | ---: | ---: | ---: | ---: |
| Small category spending | 442 | 7 | 6.533 | 0.474 |
| Medium category spending | 4,363 | 7 | 36.228 | 3.670 |
| Medium expense page | 3 | 3 | 0.600 | 0.589 |
| Medium income search | 3 | 3 | 2.296 | 1.701 |
| Medium settlement page | 3 | 3 | 0.886 | 0.714 |
| Medium expense creation, first probe | 8,735 | 22 | 106.453 | 10.968 |

The previous category implementation loaded each active expense and queried its shares individually. Three grouped queries now sum active original expenses, the portions of their shares already settled, and settlements the caller paid during the period. The original expense date still controls when reimbursement reduces the payer's spending. A settlement's own date and category still control when it adds to the debtor's spending. The change preserves decimal arithmetic and keeps expense creation's before-and-after budget checks in the existing transaction.

Medium category requests removed 4,356 statements (99.8%). Medium expense creation removed 8,713 (99.7%), with median HTTP time across three writes falling from 19,514.34 to 30.36 ms. Voids still used seven statements, settlement writes twelve, and income creation four. In the controlled small-dataset probe, the locking SELECT took 1,495.94 / 1,522.47 ms (baseline / optimized), while the entire debit request took 3,288.16 / 1,664.83 ms. Both debits waited and both reversals restored the expected balance. This probe measures SQL including an intentional wait and does not isolate lock hold time or establish performance for concurrent shared-expense writes.

## Representative PostgreSQL plans

On the medium baseline, first-page expenses used a backward index scan and incremental sort (0.066 ms, 21 rows read for 20 returned). Offset 4,000 scanned 5,003 rows and sorted 4,020 (2.594 ms). The combined expense-filter count took 3.655 ms, with a join estimate of 4 versus 4,357 actual rows. Income search used a sequential scan with top-N sort (2.658 ms). The separate expense and share aggregate probes used hash aggregation (1.936 and 1.393 ms). The group debt sketch matched 375 rows via a hash join in about 1 ms. The notification index probe took 0.049 ms, recorded four shared buffer hits and removed 21 rows on its unread filter. SQL and statistics use the synthetic fixture's concentrated ownership. The plans alone do not establish an index benefit for a more diverse workload.

The token hash unique index supports a constraint. A separate ordinary index has the same key. Both remain because the benchmark did not establish a token workload benefit or measure removal impact. The measured deep offset and count warrant revisiting at higher cardinalities. Current filters, wildcard matching and offset pagination are preserved. No schema changes or new indexes were needed.

| SQL plan probe | Shared buffer hits, baseline | Execution ms, baseline | Execution ms, optimized |
| --- | ---: | ---: | ---: |
| Expense first page | 13 | 0.066 | 0.108 |
| Expense offset 4,000 | 101 | 2.594 | 2.170 |
| Combined expense count | 103 | 3.655 | 3.334 |
| Income search | 87 | 2.658 | 2.930 |
| Category expense aggregation | 102 | 1.936 | 1.864 |
| Category share aggregation | 111 | 1.393 | 1.377 |
| Group outstanding shares | 110 | 1.086 | 1.074 |
| Unread notifications | 4 | 0.049 | 0.040 |

## Sampled resources and pool

At medium 5-VU mixed load, baseline / optimized sampled backend peaks were 420% / 478% CPU and 517 / 453.7 MiB RAM. PostgreSQL peaks were 165% / 302% CPU and 87.8 / 90.0 MiB RAM. At 10 VUs, backend peaks were 635% / 473% CPU and 637.5 / 451.4 MiB RAM. PostgreSQL peaks were 235% / 582% CPU and 97.4 / 106.3 MiB RAM. A Docker CPU value of 100% represents one logical core. These are sampled peaks under different achieved throughputs, so they do not establish equal-load resource savings.

The effective Hikari pool maximum was 10. Sampled active peaks were 6 / 4 at 5 VUs and 10 / 10 at 10 VUs, with zero pending at the sample instants. The cumulative acquisition timer's reported maximum during the 10-VU sample windows was approximately 1,597.5 / 3.73 ms. Points sampled during short runs can miss transient queueing. These measurements did not justify changing pool size. JVM memory, GC, process CPU and HTTP duration samples are also captured by the runner.

## Frontend and infrastructure decisions

The unchanged frontend build produced a 405.88 kB JavaScript entry bundle (124.41 kB gzip) and 40.82 kB CSS (8.17 kB gzip). The route modules are imported eagerly. Browser startup and rendering were unmeasured, so there was no bundle change.

Redis is currently unwarranted. The category endpoint improved with PostgreSQL aggregation alone, and caching would require invalidation for expenses, reversals, budgets and settlements. Revisit with longer, fixed-rate workloads if PostgreSQL remains a limiting resource. RabbitMQ is also currently unwarranted. Existing notification writes stay within their transaction, and no notification-specific bottleneck was demonstrated. If reliable asynchronous delivery becomes a requirement, evaluate an outbox, retries and idempotent consumers alongside the operational cost.

The dataset tops out near 10,000 expense and income rows. Group cardinality, denser write contention, cold-start latency and long-duration behavior remain unmeasured. Some group paths may benefit from separate scaling tests with more memberships. These results describe a local experiment.

## Regression verification

Maven verified 156 baseline tests in 1:36 and 158 final tests in 2:37, all passing with zero skipped. These build times include test container startup and are not performance comparisons. The added tests cover constant category-query counts across dataset sizes and one-time budget threshold notifications on expense creation.

| JaCoCo | Baseline | Optimized |
| --- | ---: | ---: |
| Instructions | 75.30% | 75.65% |
| Lines | 76.98% | 77.30% |
| Branches | 59.65% | 60.42% |
| Service lines | 83.16% | 83.57% |
| AnalyticsService lines | 90.77% | 91.16% |

Frontend lint, type checking, all 11 tests and Vite production build passed. npm still reported the existing engine warnings for Node 22.17.1 and six dependency audit findings. Compose validation and actionlint passed locally.
