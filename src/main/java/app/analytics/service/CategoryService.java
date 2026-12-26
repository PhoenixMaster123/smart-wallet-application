package app.analytics.service;

import app.analytics.model.Dealings;
import app.event.AccountClosed;
import app.exception.RejectedException;
import app.transaction.model.CategoryRule;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.repository.CategoryRuleRepository;
import app.transaction.repository.TransactionRepository;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lets people decide what their payments count for. */
@Service
public class CategoryService {

    private final TransactionService transactionService;
    private final AnalyticsService analyticsService;
    private final WalletService walletService;
    private final TransactionRepository transactionRepository;
    private final CategoryRuleRepository ruleRepository;

    @Autowired
    public CategoryService(TransactionService transactionService, AnalyticsService analyticsService,
                           WalletService walletService, TransactionRepository transactionRepository,
                           CategoryRuleRepository ruleRepository) {
        this.transactionService = transactionService;
        this.analyticsService = analyticsService;
        this.walletService = walletService;
        this.transactionRepository = transactionRepository;
        this.ruleRepository = ruleRepository;
    }

    /** Only money that was spent counts for something. */
    public static boolean canChange(Transaction transaction) {
        return transaction.getType() == TransactionType.WITHDRAWAL
                && transaction.getStatus() == TransactionStatus.SUCCEEDED
                && TransactionCategory.of(transaction).isSpending();
    }

    /** What everything that is paid to them counts for, if somebody has decided that. */
    public Optional<TransactionCategory> getForAll(UUID ownerId, Dealings dealings) {
        return ruleRepository.findByOwnerIdAndPersonAndName(ownerId, dealings.person(), dealings.name())
                .map(CategoryRule::getCategory);
    }

    @Transactional
    public void change(User user, UUID paymentId, TransactionCategory category) {

        put(List.of(getChangeable(user, paymentId, category)), category);
    }

    /**
     * Also changes all others to the same person or at the same shop, and those that follow.
     *
     * @return who or what that is
     */
    @Transactional
    public Dealings changeAll(User user, UUID paymentId, TransactionCategory category) {

        // A payment that is made in the meantime would not know of it
        walletService.lockAllOf(user);

        Transaction payment = getChangeable(user, paymentId, category);
        Dealings dealings = analyticsService.dealingsAround(payment, user.getUsername())
                .orElseThrow(() -> new RejectedException("There are no others like this one."));

        put(analyticsService.getAllLike(payment, user.getUsername()).stream()
                .filter(other -> other.getType() == TransactionType.WITHDRAWAL).toList(), category);

        Optional<CategoryRule> rule = ruleRepository.findByOwnerIdAndPersonAndName(
                user.getId(), dealings.person(), dealings.name());
        if (category == TransactionCategory.of(payment)) {
            rule.ifPresent(ruleRepository::delete);
        } else {
            CategoryRule changed = rule.orElseGet(() -> CategoryRule.builder()
                    .owner(user).person(dealings.person()).name(dealings.name()).build());
            changed.setCategory(category);
            ruleRepository.save(changed);
        }

        return dealings;
    }

    @EventListener
    public void on(AccountClosed event) {
        ruleRepository.deleteAllByOwnerId(event.userId());
    }

    private Transaction getChangeable(User user, UUID paymentId, TransactionCategory category) {

        Transaction payment = transactionService.getOwnById(paymentId, user.getId());

        if (!canChange(payment)) {
            throw new RejectedException("Only money that was spent has a category.");
        }
        if (!category.isSpending()) {
            throw new RejectedException("category", "Choose a category");
        }
        return payment;
    }

    /** A payment that is back in its first category is like one that was never changed. */
    private void put(List<Transaction> payments, TransactionCategory category) {

        payments.forEach(payment -> payment.setChosenCategory(
                category == TransactionCategory.of(payment) ? null : category));
        transactionRepository.saveAll(payments);
    }
}
