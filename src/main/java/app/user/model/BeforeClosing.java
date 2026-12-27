package app.user.model;

import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.wallet.model.Wallet;

import java.util.List;

/**
 * What somebody has to do before they can close their account.
 *
 * @param wallets   those with money in them
 * @param pockets   those with money in them
 * @param onlyAdmin whether nobody else could let others in
 * @param staying   where money of theirs is in a pocket of somebody else, which keeps nobody from leaving
 */
public record BeforeClosing(List<Wallet> wallets, List<Pocket> pockets, boolean onlyAdmin,
                            List<PocketMember> staying) {

    public boolean isNothing() {
        return wallets.isEmpty() && pockets.isEmpty() && !onlyAdmin;
    }
}
