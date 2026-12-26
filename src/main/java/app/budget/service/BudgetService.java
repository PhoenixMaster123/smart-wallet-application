package app.budget.service;

import app.analytics.service.AnalyticsService;
import app.budget.model.Budget;
import app.budget.model.BudgetChange;
import app.budget.model.BudgetProgress;
import app.budget.repository.BudgetRepository;
import app.event.AccountClosed;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.user.model.User;
import app.wallet.service.WalletService;
import app.web.dto.BudgetRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Compares what was spent this month with what somebody wanted to spend at most. */
@Service
public class BudgetService {

    private final BudgetRepository budgetRepository;
    private final AnalyticsService analyticsService;
    private final WalletService walletService;

    @Autowired
    public BudgetService(BudgetRepository budgetRepository, AnalyticsService analyticsService,
                         WalletService walletService) {
        this.budgetRepository = budgetRepository;
        this.analyticsService = analyticsService;
        this.walletService = walletService;
    }

    /** The budget for everything first, then the ones that are used the most. */
    public List<BudgetProgress> getProgress(UUID ownerId) {

        List<Budget> budgets = budgetRepository.findAllByOwnerId(ownerId);
        if (budgets.isEmpty()) {
            return List.of();
        }

        LocalDate today = LocalDate.now();
        Map<TransactionCategory, BigDecimal> spent =
                analyticsService.spentSince(ownerId, today.withDayOfMonth(1).atStartOfDay());

        return budgets.stream()
                .map(budget -> BudgetProgress.of(budget, countFor(budget, spent), today))
                .sorted(Comparator.comparing((BudgetProgress budget) -> budget.category() != null)
                        .thenComparing(BudgetProgress::getPercent, Comparator.reverseOrder())
                        .thenComparing(BudgetProgress::getName))
                .toList();
    }

    /** What of it counts for this budget. */
    private static BigDecimal countFor(Budget budget, Map<TransactionCategory, BigDecimal> spent) {
        return budget.getCategory() == null
                ? spent.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                : spent.getOrDefault(budget.getCategory(), BigDecimal.ZERO);
    }

    /** What a payment has done to the budgets that it counts for. */
    public List<BudgetChange> getChanges(Transaction payment) {

        TransactionCategory category = TransactionCategory.countedFor(payment);
        List<Budget> budgets = budgetRepository.findAllByOwnerId(payment.getOwner().getId()).stream()
                .filter(budget -> budget.getCategory() == null || budget.getCategory() == category)
                .toList();
        if (budgets.isEmpty() || !category.isSpending()) {
            return List.of();
        }

        LocalDate day = payment.getCreatedOn().toLocalDate();
        Map<TransactionCategory, BigDecimal> spent =
                analyticsService.spentUpTo(payment, day.withDayOfMonth(1).atStartOfDay());
        BigDecimal price = analyticsService.inEuro(payment);

        return budgets.stream()
                .map(budget -> new BudgetChange(
                        BudgetProgress.of(budget, countFor(budget, spent).subtract(price), day),
                        BudgetProgress.of(budget, countFor(budget, spent), day)))
                .toList();
    }

    @Transactional
    public Budget create(User user, BudgetRequest request) {

        TransactionCategory category = request.getCategory();
        if (category != null && !category.isSpending()) {
            throw new RejectedException("category", "Choose what the budget is for");
        }

        // So that two of them for the same thing cannot be created at the same time
        walletService.lockAllOf(user);

        if (budgetRepository.existsByOwnerIdAndCategory(user.getId(), category)) {
            throw new RejectedException("category", "You already have a budget for that. Change it instead.");
        }

        return budgetRepository.save(Budget.builder()
                .owner(user)
                .category(category)
                .amount(request.getAmount())
                .createdOn(LocalDateTime.now())
                .build());
    }

    @Transactional
    public Budget change(User user, UUID budgetId, BigDecimal amount) {

        Budget budget = getOwn(user, budgetId);
        budget.setAmount(amount);

        return budgetRepository.save(budget);
    }

    @Transactional
    public Budget remove(User user, UUID budgetId) {

        Budget budget = getOwn(user, budgetId);
        budgetRepository.delete(budget);

        return budget;
    }

    @EventListener
    public void on(AccountClosed event) {
        budgetRepository.deleteAllByOwnerId(event.userId());
    }

    private Budget getOwn(User user, UUID budgetId) {
        return budgetRepository.findByIdAndOwnerId(budgetId, user.getId())
                .orElseThrow(() -> new NotFoundException("Budget by id " + budgetId + " not found"));
    }
}
