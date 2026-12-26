package app.exchange.service;

import app.exception.RejectedException;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What one euro buys in the other currencies. The rates in application.properties
 * decide which currencies are on offer, and they apply until there are newer ones.
 */
@ConfigurationProperties(prefix = "exchange")
public class ExchangeRates {

    public static final Currency EURO = Currency.getInstance("EUR");

    private static final int CENTS = 2;

    private static final int RATE_DIGITS = 8;

    /** Like the bank publishes them. */
    private static final MathContext SHOWN = new MathContext(5);

    /** Only ever replaced as a whole, so they are always from the same day. */
    private volatile Rates rates;

    /** @param rates by currency, how much of it one euro buys */
    public ExchangeRates(LocalDate date, Map<Currency, BigDecimal> rates) {
        this.rates = Rates.of(date, rates);
    }

    /**
     * Replaces the rates if there are newer ones. If one of them is missing or
     * makes no sense, all stay as they are.
     *
     * @param latest by the code of the currency, maybe for more currencies than are on offer
     * @return whether they were newer
     */
    public boolean update(LocalDate date, Map<String, BigDecimal> latest) {

        if (!date.isAfter(getDate())) {
            return false;
        }

        Map<Currency, BigDecimal> newer = new LinkedHashMap<>();
        getCurrencies().stream().filter(currency -> !currency.equals(EURO))
                .forEach(currency -> newer.put(currency, latest.get(currency.getCurrencyCode())));
        rates = Rates.of(date, newer);

        return true;
    }

    /** The day the rates are from. */
    public LocalDate getDate() {
        return rates.date();
    }

    /** The euro first, then the others in the order of the configuration. */
    public List<Currency> getCurrencies() {
        return List.copyOf(rates.perEuro().keySet());
    }

    /** A rate as the pages show it. */
    public static BigDecimal shorten(BigDecimal rate) {
        return rate.round(SHOWN);
    }

    /** What one unit of the first currency buys of the second. */
    public BigDecimal rate(Currency from, Currency to) {
        return exchange(BigDecimal.ONE, from, to, RATE_DIGITS, RoundingMode.HALF_UP);
    }

    /** What one unit of a currency buys of each of the others. */
    public Map<Currency, BigDecimal> ratesOf(Currency from) {
        Map<Currency, BigDecimal> others = new LinkedHashMap<>();
        getCurrencies().stream().filter(currency -> !currency.equals(from))
                .forEach(currency -> others.put(currency, rate(from, currency)));

        return others;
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

    /**
     * Nobody pays another price than the one on the page.
     *
     * @param shown the day of the rates that the page has used
     * @param field where to say that there are others now
     */
    public void requireShown(LocalDate shown, Currency pricedIn, Currency paidIn, String field) {
        if (!pricedIn.equals(paidIn) && !getDate().equals(shown)) {
            throw new RejectedException(field, "The exchange rate has changed. Check what you pay now.");
        }
    }

    /** What an amount is worth in euros, for totals. */
    public BigDecimal inEuro(BigDecimal amount, Currency currency) {
        return exchange(amount, currency, EURO, CENTS, RoundingMode.HALF_UP);
    }

    private BigDecimal exchange(BigDecimal amount, Currency from, Currency to, int digits, RoundingMode rounding) {
        // They could be replaced between one side and the other
        Rates current = rates;
        // Multiplied first and rounded only once, at the end
        return amount.multiply(current.perEuro(to)).divide(current.perEuro(from), digits, rounding);
    }

    /** What one euro buys on one day. */
    private record Rates(LocalDate date, Map<Currency, BigDecimal> perEuro) {

        private static Rates of(LocalDate date, Map<Currency, BigDecimal> rates) {

            Map<Currency, BigDecimal> perEuro = new LinkedHashMap<>();
            perEuro.put(EURO, BigDecimal.ONE);

            rates.forEach((currency, rate) -> {
                if (rate == null || rate.signum() <= 0 || currency.equals(EURO)) {
                    throw new IllegalArgumentException("%s is not a rate for %s".formatted(rate, currency));
                }
                perEuro.put(currency, rate);
            });

            return new Rates(date, perEuro);
        }

        private BigDecimal perEuro(Currency currency) {
            BigDecimal rate = perEuro.get(currency);
            if (rate == null) {
                throw new IllegalArgumentException("There is no exchange rate for " + currency);
            }
            return rate;
        }
    }
}
