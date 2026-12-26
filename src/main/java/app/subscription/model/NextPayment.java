package app.subscription.model;

import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;

import java.math.BigDecimal;

/**
 * What it takes to keep a plan, as things are now.
 *
 * @param price  in euros
 * @param wallet the main wallet of its owner, which pays
 * @param amount the same in the currency of that wallet
 */
public record NextPayment(BigDecimal price, Wallet wallet, BigDecimal amount) {

    public boolean isFrozen() {
        return wallet.getStatus() == WalletStatus.INACTIVE;
    }

    /** There is enough in the wallet. */
    public boolean isCovered() {
        return wallet.getBalance().compareTo(amount) >= 0;
    }
}
