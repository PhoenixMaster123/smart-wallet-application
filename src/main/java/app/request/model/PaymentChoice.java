package app.request.model;

import app.wallet.model.Wallet;

import java.math.BigDecimal;

/**
 * One of the wallets somebody could pay a request from.
 *
 * @param price     what that would take, in the currency of the wallet
 * @param suggested the one to start with
 */
public record PaymentChoice(Wallet wallet, BigDecimal price, boolean active, boolean suggested) {
}
