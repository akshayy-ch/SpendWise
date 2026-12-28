package com.spendwise.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendwise.entity.User;
import com.spendwise.repository.UserRepository;
import com.spendwise.security.SpendWiseUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DatabaseBackedSpringTest
@AutoConfigureMockMvc
class FinancialHttpIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    private User owner;
    private final OffsetDateTime day = OffsetDateTime.parse("2024-04-10T12:00:00Z");

    @BeforeEach
    void fixture() throws Exception {
        owner = newUser();
        wallet(owner, "Cash", "100.00");
    }

    @Test
    void expenseSearchCombinesInclusiveDateRangeWithOtherFiltersAndStablePages() throws Exception {
        String a = expense(owner, "Train ticket A", "12.50", day, "Cash").get("id").asText();
        String b = expense(owner, "Train ticket B", "12.50", day.plusDays(1), "Cash").get("id").asText();
        String voided = expense(owner, "Train ticket canceled", "8.00", day, "Cash").get("id").asText();
        as(owner, patch("/api/expenses/" + voided + "/void")).andExpect(status().isOk());
        expense(owner, "Train outside range", "9.00", day.minusSeconds(1), "Cash");
        expense(owner, "Lunch", "4.00", day, "Cash");
        wallet(owner, "Travel", "20.00");
        expense(owner, "Train other wallet", "3.00", day, "Travel");

        // PostgreSQL sorts UUIDs by their unsigned bytes, equivalent to canonical string ordering.
        String firstId = a.compareTo(b) > 0 ? a : b;
        String lastId = firstId.equals(a) ? b : a;
        as(owner, expensePage(0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(firstId))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        as(owner, expensePage(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(lastId))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.last").value(true));
        as(owner, get("/api/expenses/getExpenses").param("search", "missing match"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        as(owner, get("/api/expenses/getExpenses").param("sort", "unknown,asc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void incomeSearchSupportsCaseInsensitivePartialMatchesDatesAndBothSortDirections() throws Exception {
        income("Payroll April", "20.05", day);
        income("Payroll Bonus", "35.10", day.plusDays(1));
        income("Payroll old", "50.00", day.minusDays(1));
        income("Gift", "2.00", day);
        as(owner, incomePage(0, "desc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].source").value("Payroll Bonus"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.first").value(true));
        as(owner, incomePage(1, "desc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].source").value("Payroll April"))
                .andExpect(jsonPath("$.last").value(true));
        as(owner, incomePage(0, "asc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(20.05));
        as(owner, get("/api/incomes/getIncome").param("source", "missing match"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "3.141"})
    void invalidIncomeAmountDoesNotCreditWallet(String amount) throws Exception {
        as(owner, body(post("/api/incomes/createIncome"), Map.of("source", "Payroll",
                "walletName", "Cash", "amount", new BigDecimal(amount), "incomeAt", day.toString())))
                .andExpect(status().isBadRequest());
        assertBalance(owner, 100.0);
    }

    @Test
    void exactBalanceExpenseCanBeVoidedAndRejectedWritesLeaveBalanceIntact() throws Exception {
        as(owner, body(post("/api/expenses/createExpense"), Map.of("amount", 1)))
                .andExpect(status().isBadRequest());
        String id = expense(owner, "Exact balance", "100.00", day, "Cash").get("id").asText();
        assertBalance(owner, 0.0);
        as(owner, body(post("/api/expenses/createExpense"), expensePayload("Cannot afford", "0.01", day, "Cash")))
                .andExpect(status().isConflict());
        assertBalance(owner, 0.0);
        as(owner, patch("/api/expenses/" + id + "/void"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOIDED"));
        assertBalance(owner, 100.0);
        as(owner, body(patch("/api/wallets/archiveWallet"), Map.of("walletName", "Cash", "status", "ARCHIVED")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        as(owner, body(patch("/api/wallets/activateWallet"), Map.of("walletName", "Cash", "status", "ACTIVE")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void categoryAndBudgetContractsHandleInvalidDatesAndBudgetLifecycle() throws Exception {
        as(owner, get("/api/categories/getCategories").param("filter", "CUSTOM"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        as(owner, body(post("/api/categories/createCategory"), Map.of("name", "Commute")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Commute"));
        LocalDate now = LocalDate.now();
        as(owner, body(post("/api/budgets"), Map.of("startDate", now.toString(),
                "endDate", now.minusDays(1).toString(), "overallBudget", 100)))
                .andExpect(status().isBadRequest());
        as(owner, body(post("/api/budgets"), Map.of("startDate", now.toString(),
                "endDate", now.plusDays(1).toString(), "overallBudget", 100)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.categoryBudgets").isEmpty());
        as(owner, body(patch("/api/budgets/current"), Map.of("overallBudget", 150,
                "categoryBudgets", List.of(Map.of("categoryName", "Food")))))
                .andExpect(status().isBadRequest());
        as(owner, get("/api/budgets/current"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.overallBudget").value(100));
        as(owner, body(patch("/api/budgets/current"), Map.of("overallBudget", 150)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.overallBudget").value(150));
        as(owner, delete("/api/budgets/current")).andExpect(status().isNoContent());
        as(owner, body(delete("/api/categories/deleteCategory"), Map.of("name", "Commute")))
                .andExpect(status().isOk());
    }

    @Test
    void expenseCrossingBudgetLimitNotifiesOnceForEachAffectedBudget() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        OffsetDateTime when = today.atStartOfDay().atOffset(ZoneOffset.UTC);
        income("Extra funds", "25.00", when);
        budget(today, today);

        expense(owner, "Reached budget", "100.00", when, "Cash");
        as(owner, get("/api/notifications/unread-count"))
                .andExpect(status().isOk()).andExpect(content().string("0"));

        expense(owner, "Crossed budget", "0.01", when, "Cash");
        expense(owner, "Already over budget", "0.01", when, "Cash");
        metric(owner, "budget-remaining", "-0.02");
        assertBalance(owner, 24.98);
        as(owner, get("/api/notifications").param("unread", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].type").value("BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.content[1].type").value("BUDGET_EXCEEDED"));
    }

    @Test
    void monthlyAnalyticsAccountsForRoundingPartialSettlementAndVoidedExpenses() throws Exception {
        User debtor = newUser();
        wallet(debtor, "Cash", "100.00");
        LocalDate first = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        OffsetDateTime start = first.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = start.plusMonths(1);
        metric(owner, "spent-this-month", "0");
        as(owner, get("/api/analytics/spending-by-category"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        budget(first, end.toLocalDate().minusDays(1));
        expense(owner, "Before month", "1.01", start.minusSeconds(1), "Cash");
        expense(owner, "Next month", "2.02", end, "Cash");
        String voided = expense(owner, "Canceled purchase", "3.03", start, "Cash").get("id").asText();
        as(owner, patch("/api/expenses/" + voided + "/void")).andExpect(status().isOk());

        String expenseId = expense(owner, "Shared purchase", "40.03", start, "Cash").get("id").asText();
        String group = read(as(owner, body(post("/api/groups/createGroup"), Map.of("name", "Monthly group")))
                .andExpect(status().isCreated())).get("id").asText();
        String members = "/api/groups/" + group + "/members";
        as(owner, body(post(members), Map.of("userIds", List.of(debtor.getId())))).andExpect(status().isCreated());
        as(owner, get(members)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
        String shareId = read(as(owner, body(post("/api/expense-shares/expenses/" + expenseId + "/groups/" + group),
                Map.of("userIds", List.of(debtor.getId()), "splitType", "EQUAL")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].originalAmount").value(20.01))).get(0).get("id").asText();
        as(debtor, get("/api/analytics/open-groups"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].openExpenseCount").value(1));
        metric(debtor, "you-owe", "20.01");

        String settlements = "/api/settlements/expense-shares/" + shareId;
        settle(debtor, settlements, "8.01").andExpect(status().isCreated());
        // 40.03 less the actual 8.01 received. Unpaid share is reported separately.
        metric(owner, "spent-this-month", "32.02");
        metric(owner, "budget-remaining", "67.98");
        metric(owner, "you-are-owed", "12.00");
        metric(debtor, "spent-this-month", "8.01");
        metric(debtor, "you-owe", "12.00");
        as(owner, get("/api/analytics/spending-by-category"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].categoryName").value("Food"))
                .andExpect(jsonPath("$[0].spent").value(32.02));

        settle(debtor, settlements, "12.00").andExpect(status().isCreated());
        settle(debtor, settlements, "0.01").andExpect(status().isConflict());
        metric(owner, "spent-this-month", "20.02");
        metric(debtor, "you-owe", "0");
        assertBalance(debtor, 79.99);
        assertBalance(owner, 56.94);
        as(owner, get(settlements)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
        JsonNode notifications = read(as(owner, get("/api/notifications").param("unread", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2))));
        String notification = notifications.get("content").get(0).get("id").asText();
        as(owner, patch("/api/notifications/" + notification + "/read")).andExpect(status().isNoContent());
        as(owner, get("/api/notifications").param("unread", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        as(debtor, post(members + "/leave")).andExpect(status().isOk());
        as(owner, patch("/api/groups/" + group + "/archive")).andExpect(status().isOk());
    }

    @Test
    void recentActivityOrdersAndSignsIncomeAndExpensesAndNotificationsCanBeRead() throws Exception {
        OffsetDateTime now = OffsetDateTime.now().minusMinutes(1);
        income("Recent income", "22.50", now.minusMinutes(1));
        expense(owner, "Recent expense", "5.15", now, "Cash");
        as(owner, get("/api/analytics/recent-activity")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].type").value("EXPENSE"))
                .andExpect(jsonPath("$[0].amount").value(-5.15))
                .andExpect(jsonPath("$[1].type").value("INCOME"))
                .andExpect(jsonPath("$[1].amount").value(22.50));
        as(owner, get("/api/notifications")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        as(owner, patch("/api/notifications/read-all")).andExpect(status().isNoContent());
    }

    private void metric(User caller, String path, String expected) throws Exception {
        String value = as(caller, get("/api/analytics/" + path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(value)), path);
    }

    private ResultActions settle(User debtor, String path, String amount) throws Exception {
        return as(debtor, body(post(path), Map.of("amount", new BigDecimal(amount),
                "receiverId", owner.getId(), "categoryName", "Food", "walletName", "Cash")));
    }

    private void budget(LocalDate start, LocalDate end) throws Exception {
        as(owner, body(post("/api/budgets"), Map.of("startDate", start.toString(), "endDate", end.toString(),
                "overallBudget", 100, "categoryBudgets", List.of(Map.of("categoryName", "Food", "limit", 100)))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.overallBudget").value(100));
    }

    private MockHttpServletRequestBuilder expensePage(int page) {
        return get("/api/expenses/getExpenses").param("search", "tRaIn").param("categoryName", "Food")
                .param("walletName", "Cash").param("status", "ACTIVE").param("from", day.toString())
                .param("to", day.plusDays(1).toString()).param("size", "1").param("page", String.valueOf(page))
                .param("sort", "amount,asc");
    }

    private MockHttpServletRequestBuilder incomePage(int page, String direction) {
        return get("/api/incomes/getIncome").param("source", "pAyRo").param("fromDate", day.toString())
                .param("toDate", day.plusDays(1).toString()).param("size", "1").param("page", String.valueOf(page))
                .param("sort", "amount," + direction);
    }

    private User newUser() {
        String id = UUID.randomUUID().toString();
        User user = User.builder().username("http_" + id).name("Synthetic User")
                .email(id + "@example.test").emailVerified(true).build();
        user.updatePasswordHash("unused-fixture-password");
        return users.save(user);
    }

    private void wallet(User caller, String name, String amount) throws Exception {
        as(caller, body(post("/api/wallets/createWallet"), Map.of("walletName", name, "type", "CASH",
                "initialBalance", new BigDecimal(amount)))).andExpect(status().isCreated());
    }

    private void assertBalance(User caller, double expected) throws Exception {
        as(caller, get("/api/wallets/getWallet").param("walletName", "Cash"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currentBalance").value(expected));
    }

    private void income(String source, String amount, OffsetDateTime when) throws Exception {
        as(owner, body(post("/api/incomes/createIncome"), Map.of("source", source, "walletName", "Cash",
                "incomeAt", when.toString(), "amount", new BigDecimal(amount)))).andExpect(status().isCreated());
    }

    private JsonNode expense(User caller, String title, String amount, OffsetDateTime when, String wallet) throws Exception {
        return read(as(caller, body(post("/api/expenses/createExpense"), expensePayload(title, amount, when, wallet)))
                .andExpect(status().isCreated()));
    }

    private Map<String, Object> expensePayload(String title, String amount, OffsetDateTime when, String wallet) {
        return Map.of("title", title, "walletName", wallet, "categoryName", "Food",
                "expenseAt", when.toString(), "amount", new BigDecimal(amount), "status", "ACTIVE");
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object payload) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload));
    }

    private ResultActions as(User caller, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user(new SpendWiseUserDetails(caller))));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }
}
