package app.exchange.service;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What one euro buys in the other currencies, from application.properties.
 * A currency is on offer as soon as it has a rate there.
 */
@ConfigurationProperties(prefix = "exchange")
public class ExchangeRates {

    public static final Currency EURO = Currency.getInstance("EUR");

    private static final int CENTS = 2;

    private static final int RATE_DIGITS = 8;

    /** The day the rates are from. */
    @Getter
    private final LocalDate date;

    private final Map<Currency, BigDecimal> perEuro = new LinkedHashMap<>();

    /** @param rates by currency, how much of it one euro buys */
    public ExchangeRates(LocalDate date, Map<Currency, BigDecimal> rates) {
        this.date = date;
        this.perEuro.put(EURO, BigDecimal.ONE);

        rates.forEach((currency, rate) -> {
            if (rate.signum() <= 0 || currency.equals(EURO)) {
                throw new IllegalArgumentException("%s is not a rate for %s".formatted(rate, currency));
            }
            this.perEuro.put(currency, rate);
        });
    }

    /** The euro first, then the others in the order of the configuration. */
    public List<Currency> getCurrencies() {
        return List.copyOf(perEuro.keySet());
    }

    /** What one unit of the first currency buys of the second. */
    public BigDecimal rate(Currency from, Currency to) {
        return exchange(BigDecimal.ONE, from, to, RATE_DIGITS, RoundingMode.HALF_UP);
    }

    /**
     * What arrives when an amount changes its currency. Anything less than a cent
     * is lost, so going back and forth never makes more money than there was.
     */
    public BigDecimal convert(BigDecimal amount, Currency from, Currency to) {
        return exchange(amount, from, to, CENTS, RoundingMode.DOWN);
    }

    /** What has to be paid in a currency for something that has a price in euros. */
    public BigDecimal price(BigDecimal euros, Currency currency) {
        return price(euros, EURO, currency);
    }

    /** What has to be paid in one currency so that an amount arrives in full in another one. */
    public BigDecimal price(BigDecimal arriving, Currency arrivesIn, Currency paidIn) {
        return exchange(arriving, arrivesIn, paidIn, CENTS, RoundingMode.UP);
    }

    /** What an amount is worth in euros, for totals. */
    public BigDecimal inEuro(BigDecimal amount, Currency currency) {
        return exchange(amount, currency, EURO, CENTS, RoundingMode.HALF_UP);
    }

    private BigDecimal exchange(BigDecimal amount, Currency from, Currency to, int digits, RoundingMode rounding) {
        // Multiplied first and rounded only once, at the end
        return amount.multiply(perEuro(to)).divide(perEuro(from), digits, rounding);
    }

    private BigDecimal perEuro(Currency currency) {
        BigDecimal rate = perEuro.get(currency);
        if (rate == null) {
            throw new IllegalArgumentException("There is no exchange rate for " + currency);
        }
        return rate;
    }
}
