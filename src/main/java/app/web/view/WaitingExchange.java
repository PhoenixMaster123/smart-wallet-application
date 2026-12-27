package app.web.view;

import app.exchange.model.ExchangeOrder;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;

import java.math.BigDecimal;
import java.util.stream.Stream;

/** An exchange that waits, and how things are for it now. */
public record WaitingExchange(ExchangeOrder order, BigDecimal now) {

    /** The wallet that would keep it from happening, or null. */
    public Wallet getFrozen() {
        return Stream.of(order.getFromWallet(), order.getToWallet())
                .filter(wallet -> wallet.getStatus() == WalletStatus.INACTIVE).findFirst().orElse(null);
    }

    /** There is enough in the wallet. */
    public boolean isCovered() {
        return order.getFromWallet().getBalance().compareTo(order.getAmount()) >= 0;
    }
}
