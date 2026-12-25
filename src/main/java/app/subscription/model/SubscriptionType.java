package app.subscription.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/** The plans, with everything the code enforces and the plans page promises. */
@Getter
@AllArgsConstructor
public enum SubscriptionType {
    DEFAULT("Standard", 1, 1, new BigDecimal("0.01"), BigDecimal.ZERO, BigDecimal.ZERO),
    PREMIUM("Premium", 2, 3, new BigDecimal("0.005"), new BigDecimal("19.99"), new BigDecimal("199.99")),
    ULTIMATE("Ultimate", 5, 10, BigDecimal.ZERO, new BigDecimal("49.99"), new BigDecimal("499.99"));

    private final String displayName;

    private final int walletLimit;

    private final int cardLimit;

    /** The part of an exchange that is kept, 0.01 for one percent. */
    private final BigDecimal exchangeFee;

    private final BigDecimal monthlyPrice;

    private final BigDecimal yearlyPrice;

    public String getWalletLimitLabel() {
        return walletLimit == 1 ? "1 wallet" : walletLimit + " wallets";
    }

    public String getCardLimitLabel() {
        return cardLimit == 1 ? "1 card" : cardLimit + " cards";
    }

    /** "0.5%" */
    public String getExchangeFeeLabel() {
        return exchangeFee.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    public BigDecimal priceFor(SubscriptionPeriod period) {
        return period == SubscriptionPeriod.YEARLY ? yearlyPrice : monthlyPrice;
    }
}
