package app.wallet.model;

import java.util.Currency;
import java.util.UUID;

/** What somebody who is invited to a wallet gets to know about it, which is not what is in it. */
public record WalletInvitation(UUID id, String name, Currency currency, String from) {
}
