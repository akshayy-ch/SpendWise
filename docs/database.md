# Database

Flyway owns the PostgreSQL schema. The JPA entities map to it, and Hibernate validates it at startup. The diagrams describe database cardinality. Optional foreign keys are shown on the parent end.

## Ledger and shared expenses

```mermaid
erDiagram
    USERS ||..o{ WALLETS : owns
    USERS ||..o{ EXPENSES : records
    USERS ||..o{ INCOMES : records
    USERS |o..o{ CATEGORIES : owns_custom
    WALLETS ||..o{ EXPENSES : debited_for
    WALLETS ||..o{ INCOMES : credited_for
    CATEGORIES ||..o{ EXPENSES : classifies
    USERS ||..o{ GROUPS : creates
    USERS ||--o{ GROUP_MEMBERS : joins
    GROUPS ||--o{ GROUP_MEMBERS : includes
    GROUPS ||..o{ EXPENSE_SHARES : assigns
    EXPENSES ||..o{ EXPENSE_SHARES : has
    USERS ||..o{ EXPENSE_SHARES : owes
    EXPENSE_SHARES ||..o{ SETTLEMENTS : receives_payments
    USERS ||..o{ SETTLEMENTS : pays
    USERS ||..o{ SETTLEMENTS : receives
    WALLETS ||..o{ SETTLEMENTS : debited_for
    CATEGORIES |o..o{ SETTLEMENTS : classifies
```

## Budgets and supporting records

```mermaid
erDiagram
    USERS ||..o{ BUDGET_PERIODS : owns
    USERS ||..o{ BUDGETS : owns
    BUDGET_PERIODS ||..o{ BUDGETS : contains
    CATEGORIES |o..o{ BUDGETS : scopes
    USERS ||..o{ NOTIFICATIONS : receives
    USERS ||..o{ EMAIL_VERIFICATION_TOKENS : verifies
```

Every table has a UUID `id` primary key except `group_members`, whose composite key `(group_id, user_id)` also supplies both foreign keys. Expenses reference a user, wallet and category. Income references a user and wallet. Each share references the expense, debtor and group through separate foreign keys. A share can have multiple settlement rows. Each payment references the share, payer, receiver and payer wallet. The V1 settlement category column permits null, while the current JPA mapping declares it required and the creation service resolves it. A notification’s `reference_id` has no database foreign key.

Wallet names are unique per user, group names per creator and shares per expense/debtor pair across all groups. Usernames, emails, non-null phone numbers and verification token hashes are unique. Partial unique indexes scope category names to the system or to an individual owner. The category check requires a null owner for system categories and an owner for personal categories. Budget periods require an end date at or after the start date. Each budget references a user and period. A null budget category denotes an overall budget. Duplicate budget checks live in the application and the period-and-category index is non-unique.

Amounts and budget limits use `numeric(12,2)`; optional split percentages use `numeric(5,2)`. Wallet balances cannot be negative and expense, income, share and settlement amounts are positive. A share’s remaining amount is constrained between zero and its original amount. The database prohibits identical settlement payer and receiver. Cross-record rules such as share reconciliation, wallet ownership and settlement eligibility are enforced in the financial services. There is no database trigger that computes wallet balances. See [financial workflows](financial-workflows.md).

## Timestamps and migrations

Database defaults initialize audit dates. The entities map these audit fields as database-managed. The update triggers use PostgreSQL `CURRENT_TIMESTAMP`, so changes in the same transaction can have identical timestamps. Financial event timestamps such as `expense_at` and `income_at` are separate from audit timestamps.

| Version | Change |
| --- | --- |
| [V1](../src/main/resources/db/migration/V1__initial_schema.sql) | Initial schema, constraints, indexes, timestamp function and user update trigger. |
| [V2](../src/main/resources/db/migration/V2__seed_system_categories.sql) | Seeds system categories. |
| [V3](../src/main/resources/db/migration/V3__maintain_updated_at.sql) | Adds update triggers to budget periods, budgets, categories, expense shares, expenses, group members, groups, incomes, settlements and wallets. Existing timestamps are preserved. |

Representative indexes include `(user_id, expense_at)`, `(user_id, income_at)`, separate share indexes on `expense_id` and debtor `user_id`, settlement indexes on `(payer_id, settled_at)` and `(receiver_id, settled_at)`, and notification indexes on `(recipient_id, created_at DESC)` and `(recipient_id, is_read)`. The token hash has both a unique constraint and a separate ordinary index.

The retained [historical schema dump](../spendwise-schema.sql) is reference material. Apply the Flyway migrations for new environments.
