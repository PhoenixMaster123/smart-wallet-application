package app.analytics.model;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Money in and out of the last weeks, the oldest first.
 *
 * @param range what the full height of the chart stands for: the best week in plus the heaviest
 *              week out. One scale for both, so equal lengths are equal amounts.
 * @param axis  how much of that height lies above the axis, 0 to 1
 */
public record WeeklyChart(List<WeeklyTotal> weeks, BigDecimal range, double axis) {

    private static final int WEEKS = 8;

    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    /** The Monday that the chart begins with. */
    public static LocalDate startFor(LocalDate today) {
        return today.with(DayOfWeek.MONDAY).minusWeeks(WEEKS - 1L);
    }

    /** Both functions add up what happened from their first day on and before the second one. */
    public static WeeklyChart upTo(LocalDate today, BiFunction<LocalDate, LocalDate, BigDecimal> moneyIn,
                                   BiFunction<LocalDate, LocalDate, BigDecimal> moneyOut) {

        List<WeeklyTotal> weeks = startFor(today).datesUntil(today.plusDays(1), Period.ofWeeks(1))
                .map(monday -> WeeklyTotal.builder()
                        .label(monday.format(LABEL))
                        .moneyIn(moneyIn.apply(monday, monday.plusWeeks(1)))
                        .moneyOut(moneyOut.apply(monday, monday.plusWeeks(1)))
                        .build())
                .toList();

        BigDecimal peakIn = peakOf(weeks, WeeklyTotal::getMoneyIn);
        BigDecimal range = peakIn.add(peakOf(weeks, WeeklyTotal::getMoneyOut));

        // The chart divides by the range, so it is never zero
        return range.signum() == 0 ? new WeeklyChart(weeks, BigDecimal.ONE, 0.5)
                : new WeeklyChart(weeks, range, peakIn.doubleValue() / range.doubleValue());
    }

    private static BigDecimal peakOf(List<WeeklyTotal> weeks, Function<WeeklyTotal, BigDecimal> side) {
        return weeks.stream().map(side).max(Comparator.naturalOrder()).orElse(BigDecimal.ZERO);
    }
}
