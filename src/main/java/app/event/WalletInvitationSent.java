package app.event;

import java.util.UUID;

/** Somebody may share a wallet with the one who is in it, if they want to. */
public record WalletInvitationSent(UUID walletId) {
}
