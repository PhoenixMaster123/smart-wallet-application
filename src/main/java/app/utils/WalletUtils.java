package app.utils;

import app.subscription.model.SubscriptionType;
import app.user.model.User;
import lombok.experimental.UtilityClass;

@UtilityClass
public class WalletUtils {

    public static boolean isEligibleToUnlockNewWallet(User user) {
        if (user == null || user.getSubscriptions() == null || user.getSubscriptions().isEmpty()
                || user.getWallets() == null) {
            return false;
        }

        return isEligibleToUnlockNewWallet(user.getPlan(), user.getOwnWallets().size());
    }

    public static boolean isEligibleToUnlockNewWallet(SubscriptionType plan, int walletCount) {
        return plan != SubscriptionType.DEFAULT && walletCount < plan.getWalletLimit();
    }
}
