package com.spendwise.repository;

import com.spendwise.entity.ExpenseShare;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExpenseShareRepository
        extends JpaRepository<ExpenseShare, UUID> {

    Optional<ExpenseShare> findByExpenseIdAndUserId(
            UUID expenseId,
            UUID userId
    );

    @Query("SELECT es.expense.id FROM ExpenseShare es WHERE es.id = :expenseShareId")
    Optional<UUID> findExpenseIdByShareId(@Param("expenseShareId") UUID expenseShareId);

    @Query("""
            SELECT new com.spendwise.repository.CategoryAmount(
                e.category.name, SUM(es.originalAmount - es.remainingAmount))
            FROM ExpenseShare es JOIN es.expense e
            WHERE e.user.id = :userId
              AND e.expenseAt >= :start
              AND e.expenseAt < :end
              AND e.status = com.spendwise.enums.ExpenseStatus.ACTIVE
            GROUP BY e.category.name
            """)
    List<CategoryAmount> sumSettledSharesByExpenseCategoryForPeriod(
            @Param("userId") UUID userId,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM ExpenseShare e WHERE e.id = :expenseShareId")
    Optional<ExpenseShare> findByIdForUpdate(@Param("expenseShareId")UUID expenseShareId);

    @Query("""
    SELECT CASE WHEN COUNT(es) > 0 THEN true ELSE false END
    FROM ExpenseShare es
    WHERE es.group.id = :groupId
      AND es.user.id = :userId
      AND es.remainingAmount > 0
      AND es.expense.status =
          com.spendwise.enums.ExpenseStatus.ACTIVE
""")
    boolean hasOutstandingBalance(
            @Param("groupId") UUID groupId,
            @Param("userId") UUID userId
    );

    @Query("""
        SELECT CASE WHEN COUNT(es) > 0 THEN true ELSE false END
        FROM ExpenseShare es
        WHERE es.group.id = :groupId
          AND es.remainingAmount > 0
          AND es.expense.status =
              com.spendwise.enums.ExpenseStatus.ACTIVE
    """)
    boolean hasOutstandingShares(
            @Param("groupId") UUID groupId
    );
    List<ExpenseShare> findByExpenseId(UUID expenseId);

    @EntityGraph(attributePaths = {"expense", "group"})
    List<ExpenseShare> findByUserId(UUID userId);

    @Query("""
    SELECT COALESCE(SUM(es.remainingAmount), 0)
    FROM ExpenseShare es
    WHERE es.user.id = :userId
      AND es.remainingAmount > 0
      AND es.expense.status =
          com.spendwise.enums.ExpenseStatus.ACTIVE
""")
    BigDecimal sumOutstandingAmountByUserId(
            @Param("userId") UUID userId
    );

    @Query("""
    SELECT COALESCE(SUM(es.remainingAmount), 0)
    FROM ExpenseShare es
    WHERE es.expense.user.id = :userId
      AND es.expense.expenseAt >= :start
      AND es.expense.expenseAt < :end
      AND es.remainingAmount > 0
      AND es.expense.status =
          com.spendwise.enums.ExpenseStatus.ACTIVE
""")
    BigDecimal sumAmountOwedToUserForPeriod(
            @Param("userId") UUID userId,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end
    );

    @Query("""
    SELECT es.group.id, es.group.name, COUNT(es)
    FROM ExpenseShare es
    WHERE es.user.id = :userId
      AND es.remainingAmount > 0
      AND es.expense.status =
          com.spendwise.enums.ExpenseStatus.ACTIVE
    GROUP BY es.group.id, es.group.name
""")
    List<Object[]> findOpenGroupsForUser(@Param("userId") UUID userId);
}
