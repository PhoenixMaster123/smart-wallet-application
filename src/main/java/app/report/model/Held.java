package app.report.model;

import java.math.BigDecimal;
import java.util.Currency;

/** What all wallets, or all pockets, of one currency hold together. */
public record Held(Currency currency, long count, BigDecimal amount) {
}
