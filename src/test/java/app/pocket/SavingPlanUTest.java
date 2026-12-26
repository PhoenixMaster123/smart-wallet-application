package app.pocket;

import app.pocket.model.Pocket;
import app.pocket.model.SavingPlan;
import app.schedule.model.Frequency;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@DisplayName("Saving regularly")
class SavingPlanUTest {

    private static final LocalDate FIRST = LocalDate.of(2027, 1, 31);

    private static final LocalDate LATEST = LocalDate.of(2056, 12, 26);

    private static SavingPlan plan(String amount, Frequency frequency, LocalDate nextDate) {
        return new SavingPlan(new BigDecimal(amount), frequency, FIRST, nextDate);
    }

    /** With €100.00 in it. */
    private static Pocket pocket(String target, SavingPlan plan) {
        return Pocket.builder()
                .balance(new BigDecimal("100.00"))
                .targetAmount(target == null ? null : new BigDecimal(target))
                .saving(plan)
                .build();
    }

    @ParameterizedTest
    @DisplayName("The target is reached after as many dates as that takes, and the last one may bring less")
    @CsvSource({
            "MONTHLY, 50.00, 150.00, 2027-01-31",
            "MONTHLY, 50.00, 150.01, 2027-02-28",
            "MONTHLY, 50.00, 200.00, 2027-02-28",
            "MONTHLY, 50.00, 250.00, 2027-03-31",
            "MONTHLY, 0.01, 101.20, 2036-12-31",
            "WEEKLY, 50.00, 100.01, 2027-01-31",
            "WEEKLY, 50.00, 250.00, 2027-02-14",
            "WEEKLY, 999.99, 250.00, 2027-01-31"
    })
    void whenThereIsATarget_thenItIsKnownWhenItIsReached(Frequency frequency, String amount, String target,
                                                         LocalDate day) {
        assertThat(pocket(target, plan(amount, frequency, FIRST)).getReachedOn(LATEST)).isEqualTo(day);
    }

    @Test
    @DisplayName("It is counted from the next date, and that from the first one")
    void whenSomeDatesHavePassed_thenTheRestIsCounted() {
        SavingPlan plan = plan("50.00", Frequency.MONTHLY, LocalDate.of(2027, 2, 28));

        assertThat(pocket("200.00", plan).getReachedOn(LATEST)).isEqualTo("2027-03-31");
    }

    @Test
    @DisplayName("A day that nobody will live to see is not calculated")
    void whenItTakesTooLong_thenThereIsNoDay() {
        Pocket pocket = pocket("999999999.99", plan("0.01", Frequency.WEEKLY, FIRST));

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThat(pocket.getReachedOn(LATEST)).isNull());

        // To the last day there is one
        SavingPlan yearly = plan("1.00", Frequency.MONTHLY, FIRST);
        assertThat(pocket("112.00", yearly).getReachedOn(LocalDate.of(2027, 12, 31))).isEqualTo("2027-12-31");
        assertThat(pocket("112.00", yearly).getReachedOn(LocalDate.of(2027, 12, 30))).isNull();
    }

    @Test
    void whenThereIsNoTarget_orNoPlan_orItIsPaused_thenThereIsNoDay() {
        assertThat(pocket(null, plan("50.00", Frequency.MONTHLY, FIRST)).getReachedOn(LATEST)).isNull();
        assertThat(pocket("200.00", null).getReachedOn(LATEST)).isNull();
        assertThat(pocket("200.00", plan("50.00", Frequency.MONTHLY, null)).getReachedOn(LATEST)).isNull();
    }

    @ParameterizedTest
    @DisplayName("Never more than what is missing")
    @CsvSource({"150.00, 50.00", "149.99, 49.99", "100.01, 0.01", "600.00, 50.00", ", 50.00"})
    void whenLessIsMissing_thenTheLastAmountIsSmaller(String target, String amount) {
        assertThat(pocket(target, plan("50.00", Frequency.MONTHLY, FIRST)).getNextSaving()).isEqualByComparingTo(amount);
    }

    @ParameterizedTest
    @DisplayName("The first date after a day, whatever has been saved so far")
    @CsvSource({
            "2027-01-30, 2027-01-31",
            "2027-01-31, 2027-02-28",
            "2027-02-27, 2027-02-28",
            "2027-02-28, 2027-03-31",
            "2026-12-26, 2027-01-31"
    })
    void whenItGoesOn_thenItsDatesStayTheSame(LocalDate day, LocalDate next) {
        assertThat(plan("50.00", Frequency.MONTHLY, null).firstDateAfter(day)).isEqualTo(next);
    }
}
