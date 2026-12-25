package app.subscription.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/** The plans, with everything the code enforces and the plans page promises. */
@Getter
@AllArgsConstructor
public enum SubscriptionType {
    DEFAULT("Standard", 1, BigDecimal.ZERO, BigDecimal.ZERO),
    PREMIUM("Premium", 2, new BigDecimal("19.99"), new BigDecimal("199.99")),
    ULTIMATE("Ultimate", 5, new BigDecimal("49.99"), new BigDecimal("499.99"));

    private final String displayName;

    private final int walletLimit;

    private final BigDecimal monthlyPrice;

    private final BigDecimal yearlyPrice;

    public String getWalletLimitLabel() {
        return walletLimit == 1 ? "1 wallet" : walletLimit + " wallets";
    }

    public BigDecimal priceFor(SubscriptionPeriod period) {
        return period == SubscriptionPeriod.YEARLY ? yearlyPrice : monthlyPrice;
    }
}
