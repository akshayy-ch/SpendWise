# Future AI integration readiness

The existing Spring application can remain the system of record and permission boundary. Spring could read its repositories and pass a minimal, caller-scoped request or aggregate to a future Python service. The service could return suggestions or scores without direct ledger access. Spring would continue to own authorization, monetary semantics and persistence of any user-approved changes.

| Candidate | Feasibility with current data | What still needs deciding |
| --- | --- | --- |
| Category suggestions | Expense titles, categories and prior categorized expenses support an opt-in prototype with manual acceptance. | Scope the candidate list to the user and decide how to handle sparse history and feedback. |
| Unusual spending | Amount, date, category and per-user history support exploratory comparisons when history is sufficient. | Choose minimum history, explainable thresholds and how to handle voids and settlements. |
| Personalized insights | Existing spending, income, category and budget aggregates support descriptive summaries. | Decide which insights to surface, how to communicate uncertainty and how to handle settlement-period differences. |
| Budget forecasting | Active expenses, income and budget periods support a historical projection for users with sufficient history. | Explicit recurring commitments or future obligations need additional inputs. Define the period policy for reimbursements and how to handle thin history. |

A synchronous suggestion could run with a short timeout and fallback to manual entry outside any wallet-locking transaction. Background insight generation could use a post-commit job or periodic aggregate. Any durable delivery would need bounded retries, idempotency and authorization when retrieving results. Financial entry, settlement and budgeting should continue through inference outages.

Start development with synthetic data. For real data, explicitly define consent, retention, deletion, access logging and whether inference leaves the deployment boundary. Prefer a title and caller-authorized category candidates for suggestions, or aggregates for insights, over raw ledgers. Exclude authentication tokens, emails, wallet identifiers and other users’ group records from inference payloads. Free-text titles can contain personal information and need a deliberate handling policy.
