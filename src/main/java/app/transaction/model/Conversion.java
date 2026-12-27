package app.transaction.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * What a movement was on its other side, where that has another currency.
 *
 * @param amount what arrived for money that went out, or what was paid for money that came in
 * @param rate   what one unit of the money that was paid bought
 * @param fee    the part of what was paid that was kept, in the currency it was paid in
 */
@Embeddable
public record Conversion(
        @Column(name = "other_amount") BigDecimal amount,
        @Column(name = "other_currency") Currency currency,
        @Column(name = "exchange_rate", precision = 19, scale = 8) BigDecimal rate,
        @Column(name = "exchange_fee") BigDecimal fee) {

    public Conversion withoutFee() {
        return new Conversion(amount, currency, rate, null);
    }
}
