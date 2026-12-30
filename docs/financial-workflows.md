# Financial workflows

Successful mutations commit their balance, record and in-app notification changes together. Financial validation errors or persistence failures abort the transaction. Pessimistic locking serializes conflicting writes to the same wallet or expense. Locks are scoped to rows used by the operation.

## Expense creation, income and budget alerts

```mermaid
sequenceDiagram
    participant C as API controller
    participant S as Expense or income service
    participant D as PostgreSQL
    C->>S: Validated request
    alt Expense
        S->>S: Require ACTIVE request status
        S->>D: Lock caller's wallet and resolve category
        S->>S: Check positive amount, active wallet and sufficient balance
        S->>D: Read budget state, debit wallet, save ACTIVE expense
        S->>D: Recalculate budget state and save crossed-limit alerts
    else Income
        S->>D: Lock caller's wallet
        S->>S: Check positive amount and active wallet
        S->>D: Credit locked wallet and save income
    end
    S-->>C: Financial record response
```

The expense service keeps the request status field for compatibility and persists new expenses as `ACTIVE`. Overall and category budget checks compare remaining amounts before and after the expense. An alert is created for each configured budget that goes from nonnegative to negative. Further spending while already over that budget does not trigger another crossing. Income credits the selected active wallet and saves the income record in the same transaction.

## Voids, shares and settlements

```mermaid
sequenceDiagram
    participant C as API controller
    participant S as Financial service
    participant D as PostgreSQL
    C->>S: Void expense, add shares, or settle a share
    opt Settlement
        S->>D: Resolve expense ID from share
    end
    S->>D: Lock parent expense
    alt Void
        S->>D: Check owner, active expense and absence of settlement records
        S->>D: Lock original wallet, refund and persist VOIDED status
    else Create shares
        S->>D: Check creator and participant membership in an active group
        S->>D: Save PENDING shares and participant notifications
    else Settle
        S->>D: Lock share, check debtor and active expense
        S->>D: Lock debtor wallet and validate payment
        S->>D: Save wallet debit, settlement, updated share and receiver notification
    end
    S-->>C: Updated record or records
```

- A void refunds the original wallet once, including when that wallet has since been archived. Existing shares remain in history and become non-payable. Any recorded settlement prevents a void. Locks are acquired in expense then wallet order.
- Sharing uses a separate transaction after the original expense debit. It locks the parent expense and checks active expense status, ownership, active group and active membership of the creator and participants. Equal, percentage and random splits are supported. The creator is excluded from debtor records. Duplicate expense/debtor pairs and zero-valued shares fail database constraints, rolling back the batch and its notifications.
- Settlement locks the expense, share, then debtor wallet. It requires the share debtor, the original expense payer as receiver, a category available to the debtor and an active debtor wallet. The positive payment cannot exceed either the outstanding share or the wallet balance. The debtor’s wallet is debited and the receiver gets an in-app notification. The receiver’s wallet stays unchanged. A partial payment leaves the share pending and a final payment marks it settled at zero remaining. Each payment record has `SETTLED` status, including a partial payment.

Equal and random splits calculate a slot for the creator as well as the listed debtors, then persist only the debtor slots. The final, unpersisted creator slot takes the rounding remainder. A percentage split uses the listed debtors’ percentages, which must total 100%, and assigns the rounding remainder to the last debtor. These are the implemented split rules.

## Category analytics

```mermaid
sequenceDiagram
    participant A as Analytics service
    participant D as PostgreSQL
    A->>D: Read current budget period and category budgets
    A->>D: Sum active original expenses by category in period
    A->>D: Sum original share amount minus remaining by expense category and date
    A->>D: Sum caller's paid settlements by payment category and date
    A->>A: Subtract reimbursements and add paid settlements
```

Category spending returns figures for configured category budgets in the current period, including zero-spend budgets. The grouped queries use decimal sums. The original-expense and reimbursement queries require active expenses. Category analytics performs ordinary reads. During expense creation its budget reads run inside the expense transaction while the wallet lock is held. Dashboard monthly spending and overall-budget spending apply paid and received settlements in the settlement’s period. Category spending assigns the original payer’s reimbursement to the original expense’s period and the debtor’s payment to its settlement period. A January expense repaid in February can therefore affect the overall and category figures in different periods. Which period policy should ultimately govern both views remains an open product decision.

Regression tests exercise transaction rollback, repeat void rejection, concurrent writes and exact balances. The query-count regression also checks that adding more active expenses does not increase category statement count. See [testing](testing.md).
