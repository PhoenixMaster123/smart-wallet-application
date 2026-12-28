package app.language;

import java.math.BigDecimal;
import java.util.Currency;

/** An amount in a {@link Text}. */
public record Money(BigDecimal amount, Currency currency) {
}
