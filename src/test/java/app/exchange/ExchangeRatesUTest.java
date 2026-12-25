package app.exchange;

import app.exchange.service.ExchangeRates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ExchangeRatesUTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 24);

    /** The rates tests calculate with, whatever application.properties says. */
    public static ExchangeRates rates() {
        Map<Currency, BigDecimal> perEuro = new LinkedHashMap<>();
        perEuro.put(currency("USD"), new BigDecimal("1.0695"));
        perEuro.put(currency("GBP"), new BigDecimal("0.83718"));
        perEuro.put(currency("SEK"), new BigDecimal("11.238"));
        return new ExchangeRates(DATE, perEuro);
    }

    private final ExchangeRates rates = rates();

    private static Currency currency(String code) {
        return Currency.getInstance(code);
    }

    private static BigDecimal amount(String amount) {
        return new BigDecimal(amount);
    }

    @ParameterizedTest
    @CsvSource({
            "100.00, EUR, USD, 106.95",
            // 0.93501 euros
            "1.00, USD, EUR, 0.93",
            // 7.82777 pounds, although neither side is the euro
            "10.00, USD, GBP, 7.82",
            "12.34, EUR, EUR, 12.34",
            "12.34, SEK, SEK, 12.34",
            "0.01, SEK, EUR, 0.00"
    })
    @DisplayName("What arrives is rounded down to a whole cent")
    void whenMoneyChangesItsCurrency_thenTheRateApplies(String paid, String from, String to, String arrives) {
        assertThat(rates.convert(amount(paid), currency(from), currency(to))).isEqualTo(amount(arrives));
    }

    @Test
    @DisplayName("Changing money and changing it back never leaves more than there was")
    void whenMoneyGoesThereAndBack_thenThereIsNeverMoreOfIt() {
        Random random = new Random(8);

        for (Currency from : rates.getCurrencies()) {
            for (Currency over : rates.getCurrencies()) {
                for (Currency last : rates.getCurrencies()) {
                    for (int i = 0; i < 200; i++) {
                        BigDecimal start = BigDecimal.valueOf(1 + random.nextInt(1_000_000), 2);
                        BigDecimal back = rates.convert(
                                rates.convert(rates.convert(start, from, over), over, last), last, from);

                        assertThat(back).as("%s %s over %s and %s", start, from, over, last)
                                .isLessThanOrEqualTo(start);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("A price in euros is rounded up, so what is paid is always enough")
    void whenAPriceIsPaidInAnotherCurrency_thenItIsNeverTooLittle() {
        assertThat(rates.price(amount("19.99"), currency("USD"))).isEqualTo(amount("21.38"));
        assertThat(rates.price(amount("19.99"), currency("EUR"))).isEqualTo(amount("19.99"));
        assertThat(rates.price(amount("0"), currency("USD"))).isEqualByComparingTo("0");

        for (Currency currency : rates.getCurrencies()) {
            for (String price : List.of("0.01", "19.99", "49.99", "199.99", "499.99")) {
                BigDecimal paid = rates.price(amount(price), currency);
                assertThat(rates.convert(paid, currency, currency("EUR"))).isGreaterThanOrEqualTo(amount(price));
            }
        }
    }

    @Test
    @DisplayName("What it takes for an amount to arrive in full, between any two currencies")
    void whenAnAmountHasToArrive_thenThePriceCoversIt() {
        assertThat(rates.price(amount("10.00"), currency("EUR"), currency("USD"))).isEqualTo(amount("10.70"));
        assertThat(rates.price(amount("10.00"), currency("USD"), currency("EUR"))).isEqualTo(amount("9.36"));
        assertThat(rates.price(amount("10"), currency("SEK"), currency("SEK"))).isEqualTo(amount("10.00"));

        Random random = new Random(11);
        for (Currency arrivesIn : rates.getCurrencies()) {
            for (Currency paidIn : rates.getCurrencies()) {
                for (int i = 0; i < 200; i++) {
                    BigDecimal wanted = BigDecimal.valueOf(1 + random.nextInt(1_000_000), 2);
                    BigDecimal price = rates.price(wanted, arrivesIn, paidIn);

                    assertThat(rates.convert(price, paidIn, arrivesIn)).as("%s %s paid in %s", wanted, arrivesIn, paidIn)
                            .isGreaterThanOrEqualTo(wanted);
                }
            }
        }
    }

    @Test
    void whenTotalsAreInEuros_thenTheyAreRoundedToTheNearestCent() {
        assertThat(rates.inEuro(amount("20.00"), currency("SEK"))).isEqualTo(amount("1.78"));
        assertThat(rates.inEuro(amount("10.00"), currency("USD"))).isEqualTo(amount("9.35"));
        assertThat(rates.inEuro(amount("10.5"), currency("EUR"))).isEqualTo(amount("10.50"));
    }

    @Test
    void whenAskedForTheRate_thenItIsWhatOneUnitBuys() {
        assertThat(rates.rate(currency("EUR"), currency("USD"))).isEqualByComparingTo("1.0695");
        assertThat(rates.rate(currency("USD"), currency("EUR"))).isEqualByComparingTo("0.93501636");
        assertThat(rates.rate(currency("GBP"), currency("GBP"))).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("The euro comes first and needs no rate, the others keep the order of the configuration")
    void whenListingTheCurrencies_thenTheEuroIsOneOfThem() {
        assertThat(rates.getCurrencies()).extracting(Currency::getCurrencyCode)
                .containsExactly("EUR", "USD", "GBP", "SEK");
        assertThat(rates.getDate()).isEqualTo(DATE);
    }

    @ParameterizedTest
    @CsvSource({"USD, 0", "USD, -1.07", "EUR, 1.07"})
    @DisplayName("Rates that would give money away stop the application from starting")
    void whenARateMakesNoSense_thenItIsRefused(String code, String rate) {
        Map<Currency, BigDecimal> wrong = Map.of(currency(code), amount(rate));

        assertThatThrownBy(() -> new ExchangeRates(DATE, wrong))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(code);
    }

    @Test
    void whenThereIsNoRateForACurrency_thenNothingIsConverted() {
        assertThatThrownBy(() -> rates.convert(amount("1.00"), currency("EUR"), currency("JPY")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("JPY");
    }
}
