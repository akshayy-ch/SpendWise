package com.spendwise.service;

import com.spendwise.entity.Category;
import com.spendwise.entity.User;
import com.spendwise.repository.CategoryRepository;
import com.spendwise.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DatabaseBackedSpringTest
class DatabaseTimestampTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private CategoryRepository categories;
    @Autowired private UserRepository users;

    @Test
    void everyUpdatedAtColumnHasTheDatabaseTrigger() {
        List<String> missing = jdbc.queryForList("""
                SELECT c.table_name
                FROM information_schema.columns c
                WHERE c.table_schema = 'public' AND c.column_name = 'updated_at'
                  AND NOT EXISTS (
                    SELECT 1 FROM information_schema.triggers t
                    WHERE t.event_object_schema = c.table_schema
                      AND t.event_object_table = c.table_name
                      AND t.event_manipulation = 'UPDATE'
                      AND t.action_timing = 'BEFORE'
                      AND t.action_statement = 'EXECUTE FUNCTION update_updated_at_column()'
                  )
                """, String.class);
        assertTrue(missing.isEmpty(), () -> "Missing timestamp triggers: " + missing);
    }

    @Test
    void detachedMergePreservesCreatedAtAndLetsDatabaseSetUpdatedAt() {
        String suffix = UUID.randomUUID().toString();
        User user = User.builder().name("Timestamp Test").username("timestamp_" + suffix)
                .email(suffix + "@example.test").build();
        user.updatePasswordHash("fixture-password");
        User owner = users.save(user);
        UUID id = categories.saveAndFlush(Category.builder().name("Time " + suffix)
                .user(owner).isSystem(false).build()).getId();
        Category detached = categories.findById(id).orElseThrow();
        OffsetDateTime created = detached.getCreatedAt();
        assertNotNull(created);
        assertEquals(created.toInstant(), detached.getUpdatedAt().toInstant());

        // A detached caller must not be able to overwrite a generated timestamp.
        detached.setUpdatedAt(created.minusYears(1));
        detached.setIcon("updated-icon");
        OffsetDateTime expected = transaction.execute(status -> {
            OffsetDateTime transactionTime = jdbc.queryForObject(
                    "select current_timestamp", (row, index) -> row.getObject(1, OffsetDateTime.class));
            categories.saveAndFlush(detached);
            return transactionTime;
        });

        Category reloaded = categories.findById(id).orElseThrow();
        assertEquals(created.toInstant(), reloaded.getCreatedAt().toInstant());
        assertEquals(expected.toInstant(), reloaded.getUpdatedAt().toInstant());
        assertTrue(reloaded.getUpdatedAt().isAfter(created));
        assertEquals("updated-icon", reloaded.getIcon());
    }
}
