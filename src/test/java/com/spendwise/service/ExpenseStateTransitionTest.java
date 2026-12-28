package com.spendwise.service;

import com.spendwise.dto.request.expense.CreateExpenseRequest;
import com.spendwise.dto.request.expenseShare.CreateExpenseShareRequest;
import com.spendwise.dto.request.settlement.CreateSettlementRequest;
import com.spendwise.dto.response.expenseShare.ExpenseShareResponse;
import com.spendwise.entity.*;
import com.spendwise.enums.*;
import com.spendwise.exception.ExpenseException.VoidedExpenseException;
import com.spendwise.exception.GroupExceptions.UnauthorizedGroupActionException;
import com.spendwise.repository.*;
import com.spendwise.security.SpendWiseUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DatabaseBackedSpringTest
class ExpenseStateTransitionTest {

    @Autowired private ExpenseService expenseService;
    @Autowired private ExpenseShareService expenseShareService;
    @Autowired private SettlementService settlementService;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private ExpenseShareRepository expenseShareRepository;
    @Autowired private SettlementRepository settlementRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private WalletRepository walletRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private GroupRepository groupRepository;
    @Autowired private GroupMemberRepository groupMemberRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;

    private User payer;
    private User debtor;
    private Wallet payerWallet;
    private Wallet debtorWallet;
    private Category category;
    private Group group;
    private Expense expense;

    @BeforeEach
    void setUp() {
        String id = UUID.randomUUID().toString();
        payer = saveUser("state_payer_" + id, "State Payer", "state_payer_" + id + "@test.com");
        debtor = saveUser("state_debtor_" + id, "State Debtor", "state_debtor_" + id + "@test.com");
        payerWallet = saveWallet("StatePayer-" + id.substring(0, 8), payer, "100.00");
        debtorWallet = saveWallet("StateDebtor-" + id.substring(0, 8), debtor, "200.00");
        category = categoryRepository.findByNameAndIsSystemTrue("Food").orElseThrow();
        group = groupRepository.save(Group.builder().name("StateGroup-" + id.substring(0, 8))
                .description("State transition test").status(GroupStatus.ACTIVE).user(payer).build());
        GroupMemberId payerMemberId = new GroupMemberId(group.getId(), payer.getId());
        groupMemberRepository.save(GroupMember.builder().id(payerMemberId).group(group).user(payer)
                .status(GroupMemberStatus.ACTIVE).build());
        GroupMemberId memberId = new GroupMemberId(group.getId(), debtor.getId());
        groupMemberRepository.save(GroupMember.builder().id(memberId).group(group).user(debtor)
                .status(GroupMemberStatus.ACTIVE).build());
        expense = saveExpense("State expense " + id, payer, payerWallet, "60.00");
        authenticate(payer);
    }

    @Test
    void unauthorizedSettlementRejectsActiveAndVoidedExpensesIdentically() {
        ExpenseShare share = createShare();
        String rejection = assertUnauthorizedSettlementLeavesStateUnchanged(share, ExpenseStatus.ACTIVE);
        expenseService.voidExpense(expense.getId());
        assertEquals(rejection, assertUnauthorizedSettlementLeavesStateUnchanged(share, ExpenseStatus.VOIDED));
    }

    private String assertUnauthorizedSettlementLeavesStateUnchanged(ExpenseShare share, ExpenseStatus status) {
        BigDecimal payerBalance = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        BigDecimal debtorBalance = walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance();
        long notifications = notificationRepository.count();

        var rejection = assertThrows(UnauthorizedGroupActionException.class,
                () -> settlementService.createSettlement(share.getId(), settlementRequest(new BigDecimal("10.00"))));

        assertEquals(status, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
        ExpenseShare persisted = expenseShareRepository.findById(share.getId()).orElseThrow();
        assertEquals(ExpenseShareStatus.PENDING, persisted.getStatus());
        assertEquals(share.getRemainingAmount(), persisted.getRemainingAmount());
        assertTrue(settlementRepository.findAllByExpenseShareId(share.getId()).isEmpty());
        assertEquals(notifications, notificationRepository.count());
        assertEquals(payerBalance, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        assertEquals(debtorBalance, walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
        return rejection.getMessage();
    }

    @Test
    void voidUsesBalanceCommittedByConcurrentDebit() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch debitWritten = new CountDownLatch(1);
        CompletableFuture<Integer> voidPid = new CompletableFuture<>();
        Future<?> voidResult = executor.submit(() -> {
            try {
                assertTrue(debitWritten.await(15, TimeUnit.SECONDS));
                authenticate(payer);
                transaction.executeWithoutResult(status -> {
                    voidPid.complete(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    expenseService.voidExpense(expense.getId());
                });
                return null;
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        try {
            UUID debitId = transaction.execute(status -> {
                var debit = expenseService.createExpense(createRequest("Concurrent debit", "20.00", "ACTIVE"));
                debitWritten.countDown();
                int holder = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                int waiter = voidPid.orTimeout(15, TimeUnit.SECONDS).join();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                // Commit only once PostgreSQL confirms the void is waiting for our wallet lock.
                while (System.nanoTime() < deadline) {
                    if (Boolean.TRUE.equals(jdbc.queryForObject(
                            "select ? = any(pg_blocking_pids(?))", Boolean.class, holder, waiter))) {
                        return debit.getId();
                    }
                }
                throw new AssertionError("Void did not wait for the debit transaction");
            });
            voidResult.get(15, TimeUnit.SECONDS);

            assertEquals(ExpenseStatus.VOIDED, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
            Expense debit = expenseRepository.findById(debitId).orElseThrow();
            assertEquals(ExpenseStatus.ACTIVE, debit.getStatus());
            assertEquals(new BigDecimal("20.00"), debit.getAmount());
            assertEquals(new BigDecimal("140.00"), walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void createExpenseRejectsVoidedStatusWithoutFinancialSideEffects() {
        BigDecimal balance = payerWallet.getCurrentBalance();
        String title = "Rejected voided " + UUID.randomUUID();
        CreateExpenseRequest request = createRequest(title, "20.00", ExpenseStatus.VOIDED.name());

        assertThrows(VoidedExpenseException.class, () -> expenseService.createExpense(request));

        assertEquals(balance, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        assertTrue(expenseRepository.findAll().stream().noneMatch(e -> title.equals(e.getTitle())));
    }

    @Test
    void createExpensePersistsActiveAndDebitsWallet() {
        String title = "Accepted active " + UUID.randomUUID();
        BigDecimal before = payerWallet.getCurrentBalance();

        var response = expenseService.createExpense(createRequest(title, "20.00", ExpenseStatus.ACTIVE.name()));

        assertEquals(ExpenseStatus.ACTIVE, response.getStatus());
        assertEquals(ExpenseStatus.ACTIVE, expenseRepository.findById(response.getId()).orElseThrow().getStatus());
        assertEquals(before.subtract(new BigDecimal("20.00")), walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
    }

    @Test
    void personalExpenseCanBeVoidedOnceAndRepeatedVoidChangesNothing() {
        BigDecimal before = payerWallet.getCurrentBalance();
        expenseService.voidExpense(expense.getId());
        assertEquals(ExpenseStatus.VOIDED, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
        assertEquals(before.add(expense.getAmount()), walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());

        BigDecimal afterFirstVoid = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        assertThrows(VoidedExpenseException.class, () -> expenseService.voidExpense(expense.getId()));
        assertEquals(afterFirstVoid, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
    }

    @Test
    void sharedExpenseWithoutSettlementsCanBeVoidedAndSharesCannotThenSettle() {
        ExpenseShare share = createShare();
        BigDecimal payerBefore = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        BigDecimal debtorBefore = walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance();

        expenseService.voidExpense(expense.getId());
        assertEquals(ExpenseStatus.VOIDED, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
        assertEquals(ExpenseShareStatus.PENDING, expenseShareRepository.findById(share.getId()).orElseThrow().getStatus());
        authenticate(debtor);
        ExpenseShareResponse response = expenseShareService.getMyExpenseShares().stream()
                .filter(item -> item.getId().equals(share.getId())).findFirst().orElseThrow();
        assertEquals(ExpenseStatus.VOIDED, response.getExpenseStatus());
        assertThrows(VoidedExpenseException.class, () -> settlementService.createSettlement(share.getId(), settlementRequest(share.getRemainingAmount())));

        assertEquals(payerBefore.add(expense.getAmount()), walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        assertEquals(debtorBefore, walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
        assertEquals(0, settlementRepository.findAllByExpenseShareId(share.getId()).size());
        assertEquals(ExpenseShareStatus.PENDING, expenseShareRepository.findById(share.getId()).orElseThrow().getStatus());
    }

    @Test
    void expenseWithPartialSettlementCannotBeVoided() {
        ExpenseShare share = createShare();
        authenticate(debtor);
        settlementService.createSettlement(share.getId(), settlementRequest(new BigDecimal("10.00")));
        BigDecimal payerBefore = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        BigDecimal debtorBefore = walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance();
        authenticate(payer);

        assertThrows(VoidedExpenseException.class, () -> expenseService.voidExpense(expense.getId()));

        assertEquals(ExpenseStatus.ACTIVE, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
        assertEquals(ExpenseShareStatus.PENDING, expenseShareRepository.findById(share.getId()).orElseThrow().getStatus());
        assertEquals(new BigDecimal("20.00"), expenseShareRepository.findById(share.getId()).orElseThrow().getRemainingAmount());
        assertEquals(1, settlementRepository.findAllByExpenseShareId(share.getId()).size());
        assertEquals(payerBefore, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        assertEquals(debtorBefore, walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
    }

    @Test
    void expenseWithFullSettlementCannotBeVoided() {
        ExpenseShare share = createShare();
        authenticate(debtor);
        settlementService.createSettlement(share.getId(), settlementRequest(new BigDecimal("30.00")));
        BigDecimal payerBefore = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        BigDecimal debtorBefore = walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance();
        authenticate(payer);

        assertThrows(VoidedExpenseException.class, () -> expenseService.voidExpense(expense.getId()));

        assertEquals(ExpenseStatus.ACTIVE, expenseRepository.findById(expense.getId()).orElseThrow().getStatus());
        assertEquals(ExpenseShareStatus.SETTLED, expenseShareRepository.findById(share.getId()).orElseThrow().getStatus());
        assertEquals(BigDecimal.ZERO.setScale(2), expenseShareRepository.findById(share.getId()).orElseThrow().getRemainingAmount());
        assertEquals(1, settlementRepository.findAllByExpenseShareId(share.getId()).size());
        assertEquals(payerBefore, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        assertEquals(debtorBefore, walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
    }

    @Test
    void concurrentVoidAndSettlementLeaveOneValidSerializedOutcome() throws Exception {
        ExpenseShare share = createShare();
        BigDecimal payerBefore = walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance();
        BigDecimal debtorBefore = walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Future<Boolean> voidResult = executor.submit(() -> {
            start.await();
            authenticate(payer);
            try { expenseService.voidExpense(expense.getId()); return true; }
            catch (RuntimeException rejected) { return false; }
        });
        Future<Boolean> settlementResult = executor.submit(() -> {
            start.await();
            authenticate(debtor);
            try { settlementService.createSettlement(share.getId(), settlementRequest(new BigDecimal("10.00"))); return true; }
            catch (RuntimeException rejected) { return false; }
        });
        start.countDown();
        executor.shutdown();
        assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
        boolean voidSucceeded = get(voidResult);
        boolean settlementSucceeded = get(settlementResult);

        assertNotEquals(voidSucceeded, settlementSucceeded, "the expense lock must serialize the competing transitions");
        Expense finalExpense = expenseRepository.findById(expense.getId()).orElseThrow();
        ExpenseShare finalShare = expenseShareRepository.findById(share.getId()).orElseThrow();
        int settlementCount = settlementRepository.findAllByExpenseShareId(share.getId()).size();
        if (voidSucceeded) {
            assertEquals(ExpenseStatus.VOIDED, finalExpense.getStatus());
            assertEquals(0, settlementCount);
            assertEquals(payerBefore.add(expense.getAmount()), walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
            assertEquals(debtorBefore, walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
        } else {
            assertEquals(ExpenseStatus.ACTIVE, finalExpense.getStatus());
            assertEquals(1, settlementCount);
            assertEquals(ExpenseShareStatus.PENDING, finalShare.getStatus());
            assertEquals(debtorBefore.subtract(new BigDecimal("10.00")), walletRepository.findById(debtorWallet.getId()).orElseThrow().getCurrentBalance());
            assertEquals(payerBefore, walletRepository.findById(payerWallet.getId()).orElseThrow().getCurrentBalance());
        }
    }

    @Test
    void concurrentShareCreationAndVoidCannotCreateSharesAfterVoid() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Future<Boolean> voidResult = executor.submit(() -> {
            start.await(); authenticate(payer);
            try { expenseService.voidExpense(expense.getId()); return true; }
            catch (RuntimeException rejected) { return false; }
        });
        Future<Boolean> shareResult = executor.submit(() -> {
            start.await(); authenticate(payer);
            try { createShare(); return true; }
            catch (RuntimeException rejected) { return false; }
        });
        start.countDown();
        executor.shutdown();
        assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
        boolean voidSucceeded = get(voidResult);
        boolean shareSucceeded = get(shareResult);
        assertTrue(voidSucceeded || shareSucceeded);
        Expense finalExpense = expenseRepository.findById(expense.getId()).orElseThrow();
        List<ExpenseShare> shares = expenseShareRepository.findByExpenseId(expense.getId());
        if (voidSucceeded) {
            assertEquals(ExpenseStatus.VOIDED, finalExpense.getStatus());
            assertTrue(shares.isEmpty() || shares.stream().allMatch(s -> s.getStatus() == ExpenseShareStatus.PENDING));
        } else {
            assertEquals(ExpenseStatus.ACTIVE, finalExpense.getStatus());
            assertEquals(1, shares.size());
        }
    }

    private boolean get(Future<Boolean> result) throws Exception {
        try { return result.get(30, TimeUnit.SECONDS); }
        catch (ExecutionException e) { throw new AssertionError("Concurrent operation failed unexpectedly", e.getCause()); }
    }

    private ExpenseShare createShare() {
        authenticate(payer);
        return expenseShareService.createShares(expense.getId(), group.getId(),
                CreateExpenseShareRequest.builder().userIds(List.of(debtor.getId())).splitType(SplitType.EQUAL).build())
                .stream().map(response -> expenseShareRepository.findById(response.getId()).orElseThrow()).findFirst().orElseThrow();
    }

    private CreateSettlementRequest settlementRequest(BigDecimal amount) {
        return CreateSettlementRequest.builder().amount(amount).receiverId(payer.getId())
                .walletName(debtorWallet.getWalletName()).categoryName(category.getName()).build();
    }

    private CreateExpenseRequest createRequest(String title, String amount, String status) {
        return CreateExpenseRequest.builder().title(title).description("State test").amount(new BigDecimal(amount))
                .expenseAt(OffsetDateTime.now()).walletName(payerWallet.getWalletName())
                .categoryName(category.getName()).status(status).build();
    }

    private Expense saveExpense(String title, User owner, Wallet wallet, String amount) {
        return expenseRepository.save(Expense.builder().status(ExpenseStatus.ACTIVE).title(title).description("State test")
                .amount(new BigDecimal(amount)).expenseAt(OffsetDateTime.now()).user(owner).wallet(wallet).category(category).build());
    }

    private User saveUser(String username, String name, String email) {
        User user = User.builder().username(username).name(name).email(email).build();
        user.updatePasswordHash("test-password");
        return userRepository.save(user);
    }

    private Wallet saveWallet(String name, User owner, String balance) {
        return walletRepository.save(Wallet.builder().walletName(name).type(WalletType.CASH)
                .currentBalance(new BigDecimal(balance)).status(WalletStatus.ACTIVE).user(owner).build());
    }

    private void authenticate(User user) {
        SpendWiseUserDetails details = new SpendWiseUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
