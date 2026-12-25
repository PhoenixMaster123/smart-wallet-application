package app.pocket;

import app.pocket.model.Pocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pocket")
class PocketUTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

    private static Pocket pocket(String balance, String target, LocalDate date) {
        return Pocket.builder()
                .balance(new BigDecimal(balance))
                .targetAmount(target == null ? null : new BigDecimal(target))
                .targetDate(date)
                .build();
    }

    @ParameterizedTest
    @CsvSource({
            "0.00, 600.00, 600.00, false, 0",
            "150.00, 600.00, 450.00, false, 25",
            // Not yet there is not 100 percent
            "599.99, 600.00, 0.01, false, 99",
            "600.00, 600.00, 0.00, true, 100",
            "700.00, 600.00, 0.00, true, 100"
    })
    void whenThereIsATarget_thenWhatIsMissingIsKnown(String balance, String target, String missing,
                                                     boolean reached, int percent) {
        Pocket pocket = pocket(balance, target, null);

        assertThat(pocket.getMissing()).isEqualByComparingTo(missing);
        assertThat(pocket.isReached()).isEqualTo(reached);
        assertThat(pocket.getPercent()).isEqualTo(percent);
    }

    @Test
    void whenThereIsNoTarget_thenNothingIsMissingAndNothingIsReached() {
        Pocket pocket = pocket("50.00", null, TODAY.plusMonths(3));

        assertThat(pocket.getMissing()).isZero();
        assertThat(pocket.isReached()).isFalse();
        assertThat(pocket.getNeededPerMonth(TODAY)).isNull();
    }

    @ParameterizedTest
    @DisplayName("What is missing is spread over the whole months that are left, rounded up")
    @CsvSource({
            // From 25 December there are five whole months until 1 June
            "2027-06-01, 100.00",
            "2027-02-25, 250.00",
            "2027-02-24, 500.00",
            "2027-01-25, 500.00",
            "2027-07-25, 71.43"
    })
    void whenThereIsTime_thenAnAmountPerMonthIsSuggested(LocalDate date, String perMonth) {
        assertThat(pocket("100.00", "600.00", date).getNeededPerMonth(TODAY)).isEqualByComparingTo(perMonth);
    }

    @ParameterizedTest
    @DisplayName("Within a month, after the date and with everything in it, there is nothing to suggest")
    @CsvSource({"2027-01-24, 100.00", "2026-12-25, 100.00", "2026-11-01, 100.00", "2027-06-01, 600.00"})
    void whenThereIsNoTimeOrNoNeed_thenNothingIsSuggested(LocalDate date, String balance) {
        assertThat(pocket(balance, "600.00", date).getNeededPerMonth(TODAY)).isNull();
    }
}
