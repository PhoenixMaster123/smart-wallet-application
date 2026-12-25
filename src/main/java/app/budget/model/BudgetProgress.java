package app.budget.model;

import app.transaction.model.TransactionCategory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;

/**
 * How a budget stands in the current month.
 *
 * @param category only this kind of spending, or null for all of it
 * @param daysLeft until the month is over, with today as one of them
 */
public record BudgetProgress(UUID id, TransactionCategory category, BigDecimal limit, BigDecimal spent,
                             int daysLeft) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** From how many percent on it is time to be careful. */
    private static final int CLOSE_FROM = 80;

    public static BudgetProgress of(Budget budget, BigDecimal spent, LocalDate today) {
        return new BudgetProgress(budget.getId(), budget.getCategory(), budget.getAmount(), spent,
                today.lengthOfMonth() - today.getDayOfMonth() + 1);
    }

    public String getName() {
        return category == null ? "Everything" : category.getLabel();
    }

    /** A symbol in images/icons.svg. */
    public String getIcon() {
        return category == null ? "gauge" : category.getIcon();
    }

    /** Less than nothing if more was spent. */
    public BigDecimal getLeft() {
        return limit.subtract(spent);
    }

    /** How much of it is used. Rounded down, so it is only 100 if nothing is left. */
    public long getPercent() {
        return spent.multiply(HUNDRED).divide(limit, 0, RoundingMode.DOWN).longValue();
    }

    public BudgetState getState() {
        return switch (getLeft().signum()) {
            case -1 -> BudgetState.EXCEEDED;
            case 0 -> BudgetState.USED_UP;
            default -> getPercent() < CLOSE_FROM ? BudgetState.FINE : BudgetState.CLOSE;
        };
    }

    /** What can be spent on each day that is left. Null if there is only one or if it is less than a cent. */
    public BigDecimal getPerDay() {
        BigDecimal perDay = getLeft().divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.DOWN);

        return daysLeft == 1 || perDay.signum() <= 0 ? null : perDay;
    }
}
