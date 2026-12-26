package app.exchange.service;

import app.exchange.client.dto.DailyRates;
import app.exchange.model.RateChart;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/** What the rates were in the last months. Nothing is known about it until it could be loaded. */
@Component
public class RateHistory {

    private static final int RATE_DIGITS = 8;

    private final ExchangeRates exchangeRates;

    /** The oldest first. Only ever replaced as a whole. */
    private volatile List<DailyRates> days = List.of();

    @Autowired
    public RateHistory(ExchangeRates exchangeRates) {
        this.exchangeRates = exchangeRates;
    }

    /** Whether there are newer rates in use than the last ones in here. */
    public boolean isOutdated() {
        return days.isEmpty() || days.get(days.size() - 1).date().isBefore(exchangeRates.getDate());
    }

    /** @param latest the oldest first */
    public void replace(List<DailyRates> latest) {
        days = List.copyOf(latest);
    }

    /**
     * How a rate has moved until now.
     *
     * @param length how many days to look back
     * @return empty if nothing is known about the days before
     */
    public Optional<RateChart> getChart(Currency from, Currency to, int length) {

        LocalDate now = exchangeRates.getDate();
        LocalDate first = now.minusDays(length);
        TreeMap<LocalDate, BigDecimal> rates = new TreeMap<>();

        for (DailyRates day : days) {
            BigDecimal paid = perEuro(day, from);
            BigDecimal bought = perEuro(day, to);
            // A day without one of the two is left out
            if (!day.date().isBefore(first) && day.date().isBefore(now) && paid.signum() > 0 && bought.signum() > 0) {
                rates.put(day.date(), bought.divide(paid, RATE_DIGITS, RoundingMode.HALF_UP));
            }
        }
        if (rates.isEmpty()) {
            return Optional.empty();
        }
        rates.put(now, exchangeRates.rate(from, to));

        return Optional.of(RateChart.of(rates));
    }

    private static BigDecimal perEuro(DailyRates day, Currency currency) {
        return currency.equals(ExchangeRates.EURO) ? BigDecimal.ONE
                : day.perEuro().getOrDefault(currency.getCurrencyCode(), BigDecimal.ZERO);
    }
}
