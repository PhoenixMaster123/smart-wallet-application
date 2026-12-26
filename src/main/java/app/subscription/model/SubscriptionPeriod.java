package app.subscription.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;

@Getter
@AllArgsConstructor
public enum SubscriptionPeriod {
    MONTHLY("Monthly (1 month)"),
    YEARLY("Yearly (12 months)");

    private final String displayName;

    /** The day on which a period is over that begins on this one. */
    public LocalDate after(LocalDate first) {
        return this == YEARLY ? first.plusYears(1) : first.plusMonths(1);
    }
}
