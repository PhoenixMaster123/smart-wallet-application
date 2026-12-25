package app.report.model;

import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

/**
 * The transactions of one day that have all of this in common.
 *
 * @param description empty if there is a category, which says enough
 */
public record DayTotal(LocalDate day, TransactionType type, TransactionStatus status, TransactionCategory category,
                       String description, String failureReason, Currency currency, long count, BigDecimal amount) {

    /** Older transactions were stored without one. */
    @Override
    public TransactionCategory category() {
        return TransactionCategory.of(category, description);
    }

    /** Somebody paid, or tried to: another person, a shop or a plan. */
    public boolean isPayment() {
        return type == TransactionType.WITHDRAWAL && category().isSpending();
    }

    public boolean isSettled() {
        return status == TransactionStatus.SUCCEEDED;
    }
}
