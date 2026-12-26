package app.schedule.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;

/** How often something happens by itself, like a scheduled transfer. */
@Getter
@AllArgsConstructor
public enum Frequency {
    ONCE("Once"),
    WEEKLY("Every week"),
    MONTHLY("Every month");

    private final String label;

    /**
     * The next date after a certain day. It is always counted from the first one, so
     * the 31st becomes the last day of a shorter month and the 31st again after it.
     *
     * @param day not before the first one
     * @return null if there is none
     */
    public LocalDate after(LocalDate first, LocalDate day) {
        return switch (this) {
            case ONCE -> null;
            case WEEKLY -> first.plusWeeks(ChronoUnit.WEEKS.between(first, day) + 1);
            case MONTHLY -> {
                long months = ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(day));
                LocalDate thisMonth = first.plusMonths(months);

                yield thisMonth.isAfter(day) ? thisMonth : first.plusMonths(months + 1);
            }
        };
    }
}
