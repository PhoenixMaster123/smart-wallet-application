package app.exchange;

import app.exchange.client.dto.DailyRates;
import app.exchange.model.RateChart;
import app.exchange.service.ExchangeRates;
import app.exchange.service.RateHistory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** One euro is 1.0695 dollars and 11.238 kronor today. */
public class RateHistoryUTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency SEK = Currency.getInstance("SEK");

    private final ExchangeRates exchangeRates = ExchangeRatesUTest.rates();

    private final RateHistory history = new RateHistory(exchangeRates);

    /** @param rates like "USD 1.05" */
    private static DailyRates daysAgo(int days, String... rates) {
        Map<String, BigDecimal> perEuro = new HashMap<>();
        Arrays.stream(rates).map(rate -> rate.split(" "))
                .forEach(rate -> perEuro.put(rate[0], new BigDecimal(rate[1])));

        return new DailyRates(TODAY.minusDays(days), perEuro);
    }

    private List<String> ratesOf(Currency from, Currency to, int length) {
        return history.getChart(from, to, length).map(RateChart::days).orElse(List.of()).stream()
                .map(day -> day.rate().stripTrailingZeros().toPlainString()).toList();
    }

    @Test
    void whenNothingIsKnown_thenThereIsNoChart() {
        assertThat(history.isOutdated()).isTrue();
        assertThat(history.getChart(EUR, USD, 90)).isEmpty();
    }

    @Test
    void whenOnlyTheRatesOfTodayAreKnown_thenThereIsNoChart() {
        history.replace(List.of(daysAgo(0, "USD 1.0695")));

        assertThat(history.getChart(EUR, USD, 90)).isEmpty();
    }

    @Test
    @DisplayName("The chart ends with the rate that applies now, whether the file has this day already or not")
    void whenDaysAreKnown_thenTheChartEndsWithTheRateInUse() {
        history.replace(List.of(daysAgo(2, "USD 1.05"), daysAgo(1, "USD 1.06")));
        assertThat(ratesOf(EUR, USD, 30)).containsExactly("1.05", "1.06", "1.0695");

        history.replace(List.of(daysAgo(2, "USD 1.05"), daysAgo(1, "USD 1.06"), daysAgo(0, "USD 5")));
        assertThat(ratesOf(EUR, USD, 30)).containsExactly("1.05", "1.06", "1.0695");
        assertThat(history.getChart(EUR, USD, 30).orElseThrow().getNow().date()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("The bank may publish new rates between the two files. The chart ends with the ones on the page")
    void whenTheHistoryIsAheadOfTheRates_thenTheChartStillEndsWithTheRateInUse() {
        history.replace(List.of(daysAgo(1, "USD 1.06"), daysAgo(0, "USD 1.0695"), daysAgo(-1, "USD 1.2")));

        assertThat(ratesOf(EUR, USD, 30)).containsExactly("1.06", "1.0695");
    }

    @Test
    void whenDaysAreTooLongAgo_thenTheyAreLeftOut() {
        history.replace(List.of(daysAgo(91, "USD 1.01"), daysAgo(90, "USD 1.02"), daysAgo(31, "USD 1.03"),
                daysAgo(30, "USD 1.04"), daysAgo(1, "USD 1.05")));

        assertThat(ratesOf(EUR, USD, 30)).containsExactly("1.04", "1.05", "1.0695");
        assertThat(ratesOf(EUR, USD, 90)).containsExactly("1.02", "1.03", "1.04", "1.05", "1.0695");
    }

    @Test
    void whenNeitherIsTheEuro_thenBothRatesCount() {
        history.replace(List.of(daysAgo(1, "USD 1.25", "SEK 10")));

        assertThat(ratesOf(USD, SEK, 30)).containsExactly("8", "10.50771388");
        assertThat(ratesOf(SEK, USD, 30)).containsExactly("0.125", "0.09516818");
        assertThat(ratesOf(SEK, EUR, 30)).containsExactly("0.1", "0.0889838");
    }

    @Test
    @DisplayName("A day on which one of the two is missing says nothing, but the others still do")
    void whenADayHasNoRate_thenItIsLeftOut() {
        history.replace(List.of(daysAgo(4, "USD 1.05", "SEK 10"), daysAgo(3, "USD 1.06"), daysAgo(2, "SEK 0"),
                daysAgo(1, "SEK 11")));

        assertThat(ratesOf(EUR, SEK, 30)).containsExactly("10", "11", "11.238");
        assertThat(ratesOf(SEK, EUR, 30)).hasSize(3);
        assertThat(ratesOf(EUR, USD, 30)).containsExactly("1.05", "1.06", "1.0695");
    }

    @Test
    void whenNewerRatesAreInUse_thenItIsOutdated() {
        history.replace(List.of(daysAgo(1, "USD 1.06"), daysAgo(0, "USD 1.0695")));
        assertThat(history.isOutdated()).isFalse();

        exchangeRates.update(TODAY.plusDays(4),
                Map.of("USD", BigDecimal.ONE, "GBP", BigDecimal.ONE, "SEK", BigDecimal.ONE));
        assertThat(history.isOutdated()).isTrue();
    }
}
