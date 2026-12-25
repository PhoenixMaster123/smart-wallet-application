package app.exchange.model;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * What an exchange gives right now.
 *
 * @param amount   what leaves the first wallet, with the fee in it
 * @param rate     what one unit of it buys
 * @param received what arrives in the second wallet
 */
public record Quote(BigDecimal amount, Currency from, Currency to, BigDecimal fee, BigDecimal rate,
                    BigDecimal received) {

    /** Between wallets in the same currency money only changes its place. */
    public boolean isConverted() {
        return !from.equals(to);
    }
}
