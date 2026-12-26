package app.exchange;

import app.exchange.model.RateChart;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** How the rates of some days become a line, and what is said about it. */
public class RateChartUTest {

    private static final LocalDate FIRST = LocalDate.of(2026, 12, 21);

    /** One rate for each day, with spaces between them. */
    private static RateChart chartOf(String rates) {
        TreeMap<LocalDate, BigDecimal> days = new TreeMap<>();
        for (String rate : rates.split(" ")) {
            days.put(FIRST.plusDays(days.size()), new BigDecimal(rate));
        }
        return RateChart.of(days);
    }

    @Test
    @DisplayName("The line goes from the left to the right, its highest rate at the top and its lowest at the bottom")
    void whenTheRateMoves_thenTheLineFollows() {
        assertThat(chartOf("1.05 1.10 1.06 1.00 1.04").getPath())
                .isEqualTo("M0.0 50.0 L25.0 0.0 L50.0 40.0 L75.0 100.0 L100.0 60.0");
    }

    @Test
    void whenTheRateNeverChanges_thenTheLineIsInTheMiddle() {
        assertThat(chartOf("7.46 7.46 7.46").getPath()).isEqualTo("M0.0 50.0 L50.0 50.0 L100.0 50.0");
    }

    @Test
    @DisplayName("If several days have the highest or the lowest rate, the latest of them is named")
    void whenARateComesBack_thenItsLatestDayCounts() {
        RateChart chart = chartOf("1.00 1.10 1.00 1.10 1.05");

        assertThat(chart.getLowest().date()).isEqualTo(FIRST.plusDays(2));
        assertThat(chart.getHighest().date()).isEqualTo(FIRST.plusDays(3));
        assertThat(chart.getNow().date()).isEqualTo(FIRST.plusDays(4));
    }

    @ParameterizedTest
    @CsvSource({"1.0000 2.0000 1.0120, 1.2", "1.0695 1.0500, -1.8", "1.07 1.08 1.07, 0.0", "1.0000 1.0004, 0.0"})
    @DisplayName("From the first day to the last one, whatever was between them")
    void whenTheRateChanges_thenByHowManyPercent(String rates, BigDecimal percent) {
        assertThat(chartOf(rates).getChange()).isEqualTo(percent);
    }

    @ParameterizedTest
    @CsvSource({
            "1.00 1.01 1.02, 2, 2",
            "1.02 1.01 1.00, 2, 0",
            "1.00 1.02 1.01 1.01, 3, 1"
    })
    @DisplayName("Today is compared with the days before. One with the same rate was not worse")
    void whenTodayIsCompared_thenWithTheDaysBefore(String rates, int earlier, int worse) {
        assertThat(chartOf(rates).getEarlier()).isEqualTo(earlier);
        assertThat(chartOf(rates).getWorse()).isEqualTo(worse);
    }
}
