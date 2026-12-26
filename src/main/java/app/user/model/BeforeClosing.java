package app.user.model;

import app.pocket.model.Pocket;
import app.wallet.model.Wallet;

import java.util.List;

/**
 * What somebody has to do before they can close their account.
 *
 * @param wallets   those with money in them
 * @param pockets   those with money in them
 * @param onlyAdmin whether nobody else could let others in
 */
public record BeforeClosing(List<Wallet> wallets, List<Pocket> pockets, boolean onlyAdmin) {

    public boolean isNothing() {
        return wallets.isEmpty() && pockets.isEmpty() && !onlyAdmin;
    }
}
