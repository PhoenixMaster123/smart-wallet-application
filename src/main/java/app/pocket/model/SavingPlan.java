package app.pocket.model;

import app.schedule.model.Frequency;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * What goes into a pocket every week or every month.
 *
 * @param amount   in the currency of the pocket
 * @param firstDay all the other dates are counted from this one
 * @param nextDate the date that nothing has been put aside for yet, or null while it is paused
 */
@Embeddable
public record SavingPlan(
        @Column(name = "saving_amount") BigDecimal amount,
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
        @Column(name = "saving_frequency", length = 20) Frequency frequency,
        @Column(name = "saving_first_day") LocalDate firstDay,
        @Column(name = "saving_next_date") LocalDate nextDate) {

    public boolean isPaused() {
        return nextDate == null;
    }

    public boolean isDue(LocalDate today) {
        return !isPaused() && !nextDate.isAfter(today);
    }

    /** The first of its dates after a certain day, whatever has been put aside so far. */
    public LocalDate firstDateAfter(LocalDate day) {
        return firstDay.isAfter(day) ? firstDay : frequency.after(firstDay, day);
    }

    public SavingPlan withNextDate(LocalDate date) {
        return new SavingPlan(amount, frequency, firstDay, date);
    }

    /** The date on which it has brought a certain sum, or null if that comes after the latest day. */
    LocalDate dateOf(BigDecimal sum, LocalDate latest) {

        long dates = sum.divide(amount, 0, RoundingMode.UP).longValueExact();
        LocalDate date = nextDate;

        for (long count = 1; count < dates && !date.isAfter(latest); count++) {
            date = frequency.after(firstDay, date);
        }
        return date.isAfter(latest) ? null : date;
    }
}
