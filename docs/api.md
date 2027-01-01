# API reference guide

Business routes use `/api`. Public authentication routes use `/api/v1/auth`. Use the standalone backend at `http://localhost:8080`, or the loopback frontend origin for Compose. After login, send the returned JWT as an `Authorization: Bearer` header for protected endpoints. Administrative methods require the administrator role. Login requires a verified account. With the default policy, new accounts verify using an emailed link that expires after 30 minutes. In demo mode new accounts are created as verified.

## Resource groups

| Base path | Operations |
| --- | --- |
| `/api/v1/auth` | Registration, login, verification and resend. |
| `/api/wallets` | Create, list, retrieve, archive and reactivate wallets. |
| `/api/expenses`, `/api/incomes` | Create and list financial entries. Expenses can be voided. |
| `/api/categories`, `/api/budgets` | Manage personal categories and current budgets. |
| `/api/groups`, `/api/groups/{groupId}/members` | Create and archive groups, list membership, add or remove members, and leave. |
| `/api/expense-shares`, `/api/settlements` | Split expenses, view obligations, record payments and retrieve history. |
| `/api/notifications`, `/api/analytics` | Read or mark notifications, view spending, outstanding amounts, groups and recent activity. |
| `/api/users`, `/api/admin/users`, `/api/admin/categories` | Current profile, user search, admin user and role operations, and system category maintenance. |

Expenses, income, notifications and the caller’s settlement history accept zero-based `page`, `size` up to 100, and `sort=field,direction`. These four paginated resources use an allowed list of sort fields and return `content`, `page`, `size`, `totalElements`, `totalPages`, `first` and `last`. For example, expenses accept `sort=expenseAt,desc`. Other list endpoints can return arrays directly.

Expense filters include `search` (title), `categoryName`, `walletName`, `status`, `from` and `to`. Income uses `source`, `fromDate` and `toDate`. Both searches are case-insensitive substring matches with SQL wildcard behavior for `%` and `_`. Date filters include their endpoints and accept offset timestamps.

Request DTO and domain validation can return 400. Protected endpoints can return 401 or 403. Missing records and conflicts can return 404 and 409 respectively. Error responses normally include `status`, `error`, `message` and `timestamp`. Bean Validation can also populate the field-level `errors` map. Authentication and authorization handlers are separate from controller validation.

## Ordinary usage

List the first 20 recent matching expenses. Add the authenticated header in the local client.

```http
GET /api/expenses/getExpenses?search=lunch&status=ACTIVE&page=0&size=20
```

Create a synthetic expense with an existing wallet and category using `POST /api/expenses/createExpense`. The successful response is HTTP 201 with the ID, title, amount, category and wallet names, status, and expense timestamp.

```json
{
  "title": "Team lunch",
  "amount": 12.50,
  "expenseAt": "2026-01-15T12:30:00Z",
  "walletName": "Cash",
  "categoryName": "Food",
  "status": "ACTIVE"
}
```

Explore schemas at `/swagger-ui.html` and `/v3/api-docs` on the standalone backend. Select **Authorize** in Swagger UI to supply a local JWT for protected operations. The security configuration permits the documentation and health routes on the backend. Local Nginx proxies `/api/` to the backend. Use the standalone backend directly for Swagger and `/actuator/health`. See the [hosted configuration status](architecture.md#container-and-hosted-deployment) for the Vercel rewrite. Controller annotations summarize common outcomes. The DTOs and HTTP regression tests capture runtime details. [OpenAPI configuration](../src/main/java/com/spendwise/config/OpenAPIConfig.java) · [HTTP tests](../src/test/java/com/spendwise/service/FinancialHttpIntegrationTest.java)
