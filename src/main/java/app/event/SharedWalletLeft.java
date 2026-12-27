package app.event;

import app.user.model.User;
import app.wallet.model.Wallet;

/** One of two people no longer uses the wallet, so it belongs to the other one. */
public record SharedWalletLeft(Wallet wallet, User person) {
}
