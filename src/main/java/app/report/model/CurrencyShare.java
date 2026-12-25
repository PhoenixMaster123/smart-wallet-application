package app.report.model;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * What is held in one currency.
 *
 * @param share the part of everything that it is worth, 0 to 1
 */
public record CurrencyShare(Currency currency, BigDecimal amount, double share) {
}
