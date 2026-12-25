package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;
import java.util.function.UnaryOperator;

/** The stretches of time the activity page offers. */
@Getter
@AllArgsConstructor
public enum TransactionPeriod {
    DAYS_30("Last 30 days", today -> today.minusDays(29), today -> today.plusDays(1)),
    DAYS_90("Last 90 days", today -> today.minusDays(89), today -> today.plusDays(1)),
    THIS_MONTH("This month", today -> today.withDayOfMonth(1), today -> today.plusDays(1)),
    LAST_MONTH("Last month", today -> today.withDayOfMonth(1).minusMonths(1), today -> today.withDayOfMonth(1)),
    THIS_YEAR("This year", today -> today.withDayOfYear(1), today -> today.plusDays(1)),
    LAST_YEAR("Last year", today -> today.withDayOfYear(1).minusYears(1), today -> today.withDayOfYear(1));

    private final String label;

    private final UnaryOperator<LocalDate> start;

    private final UnaryOperator<LocalDate> end;

    public LocalDate from(LocalDate today) {
        return start.apply(today);
    }

    /** The first day that is no longer part of it. */
    public LocalDate until(LocalDate today) {
        return end.apply(today);
    }
}
