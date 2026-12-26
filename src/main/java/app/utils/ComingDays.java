package app.utils;

import app.exception.RejectedException;

import java.time.LocalDate;

/** Days that somebody chooses for something that is still to come. */
public final class ComingDays {

    private static final int YEARS = 30;

    private ComingDays() {
    }

    /** The last one that can be chosen. A year like 2206 is a typing mistake, and nothing would ever happen. */
    public static LocalDate last() {
        return LocalDate.now().plusYears(YEARS);
    }

    /** @param field where the form shows that the day is too far away */
    public static void requireInReach(LocalDate day, String field) {
        if (day.isAfter(last())) {
            throw new RejectedException(field, "Choose a day in the next %d years".formatted(YEARS));
        }
    }
}
