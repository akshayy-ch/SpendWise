package com.spendwise.service;

import com.spendwise.entity.User;
import com.spendwise.repository.CategoryRepository;
import com.spendwise.repository.UserRepository;
import com.spendwise.security.SpendWiseUserDetails;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DatabaseBackedSpringTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session.events.log=false"
})
class CategoryAnalyticsQueryTest {
    @Autowired private MockMvc mvc;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private CategoryRepository categories;

    @Test
    void categoryQueryCountDoesNotGrowWithExpenseCount() throws Exception {
        String suffix = UUID.randomUUID().toString();
        User owner = User.builder().name("Analytics Query Fixture").username("query_" + suffix)
                .email(suffix + "@example.test").emailVerified(true).build();
        owner.updatePasswordHash("unused-fixture-password");
        UUID ownerId = users.save(owner).getId();
        UUID category = categories.findByNameAndIsSystemTrue("Food").orElseThrow().getId();
        UUID wallet = jdbc.queryForObject("""
                INSERT INTO wallets (user_id, wallet_name, type, current_balance, status)
                VALUES (?, 'Cash', 'CASH', 500, 'ACTIVE') RETURNING id
                """, UUID.class, ownerId);
        LocalDate first = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        UUID period = jdbc.queryForObject("""
                INSERT INTO budget_periods (user_id, start_date, end_date)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, ownerId, first, first.plusMonths(1).minusDays(1));
        jdbc.update("""
                INSERT INTO budgets (user_id, category_id, budget_limit, budget_period_id)
                VALUES (?, ?, 500, ?)
                """, ownerId, category, period);
        OffsetDateTime start = first.atStartOfDay().atOffset(ZoneOffset.UTC);
        insertExpenses(ownerId, wallet, category, start, "ACTIVE", 1);
        insertExpenses(ownerId, wallet, category, start, "VOIDED", 2);
        insertExpenses(ownerId, wallet, category, start.plusMonths(1), "ACTIVE", 2);

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        long small = statements(statistics, owner, 10.25);
        insertExpenses(ownerId, wallet, category, start, "ACTIVE", 24);
        long large = statements(statistics, owner, 256.25);

        assertEquals(small, large, "The category summary must not issue per-expense statements");
        assertTrue(large <= 6, "Category aggregation exceeded the expected query budget: " + large);
    }

    private long statements(Statistics statistics, User owner, double expected) throws Exception {
        long before = statistics.getPrepareStatementCount();
        mvc.perform(get("/api/analytics/spending-by-category").with(user(new SpendWiseUserDetails(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].categoryName").value("Food"))
                .andExpect(jsonPath("$[0].spent").value(expected));
        return statistics.getPrepareStatementCount() - before;
    }

    private void insertExpenses(UUID owner, UUID wallet, UUID category, OffsetDateTime at, String status, int count) {
        jdbc.update("""
                INSERT INTO expenses (user_id, wallet_id, category_id, title, amount, expense_at, status)
                SELECT ?, ?, ?, 'Synthetic meal', 10.25, ?, ? FROM generate_series(1, ?)
                """, owner, wallet, category, at, status, count);
    }
}
