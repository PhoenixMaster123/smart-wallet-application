package app.subscription;

import app.subscription.model.SubscriptionPeriod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionPeriodUTest {

    @ParameterizedTest
    @CsvSource({
            "MONTHLY, 2026-12-26, 2027-01-26",
            "MONTHLY, 2027-01-31, 2027-02-28",
            "MONTHLY, 2028-01-31, 2028-02-29",
            "YEARLY, 2026-12-26, 2027-12-26",
            "YEARLY, 2027-03-01, 2028-03-01",
            "YEARLY, 2028-02-29, 2029-02-28"
    })
    void whenAPeriodBeginsOnADay_thenItIsOverOnTheSameDayOfTheMonth(SubscriptionPeriod period, LocalDate first,
                                                                    LocalDate over) {
        assertThat(period.after(first)).isEqualTo(over);
    }
}
