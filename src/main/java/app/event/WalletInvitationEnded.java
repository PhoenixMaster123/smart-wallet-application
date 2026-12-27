package app.event;

import app.user.model.User;
import app.wallet.model.Wallet;

/** An invitation to share a wallet is no longer open. */
public record WalletInvitationEnded(Wallet wallet, User person, InvitationOutcome outcome) {
}
