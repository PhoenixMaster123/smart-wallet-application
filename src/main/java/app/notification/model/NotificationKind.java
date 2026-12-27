package app.notification.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** What a notification is about. */
@Getter
@AllArgsConstructor
public enum NotificationKind {
    MONEY_RECEIVED("arrow-down-left"),
    REQUEST_RECEIVED("hand-coins"),
    REQUEST_DECLINED("hand-coins"),
    CARD_DECLINED("credit-card"),
    SHOP_CHARGED("calendar-sync"),
    BUDGET_CLOSE("gauge"),
    BUDGET_REACHED("gauge"),
    SCHEDULE_PAID("calendar-clock"),
    SCHEDULE_FAILED("calendar-clock"),
    SCHEDULE_ENDED("calendar-clock"),
    PLAN_DUE("crown"),
    PLAN_RENEWED("crown"),
    PLAN_ENDED("crown"),
    PLAN_UNPAID("crown"),
    SAVING_FAILED("piggy-bank"),
    TARGET_REACHED("piggy-bank"),
    POCKET_INVITATION("users"),
    POCKET_JOINED("users"),
    POCKET_DECLINED("users"),
    POCKET_LEFT("users"),
    POCKET_USED("users"),
    GROUP_INVITATION("users"),
    GROUP_JOINED("users"),
    GROUP_DECLINED("users"),
    GROUP_BILL("receipt-text"),
    GROUP_BILL_REMOVED("receipt-text"),
    GROUP_SETTLED("circle-check"),
    WALLET_INVITATION("users"),
    WALLET_JOINED("users"),
    WALLET_DECLINED("users"),
    WALLET_LEFT("users"),
    WALLET_USED("wallet"),
    RATE_REACHED("bell-ring"),
    EXCHANGE_DONE("repeat"),
    EXCHANGE_FAILED("repeat"),
    NEW_BROWSER("shield-check");

    /** A symbol in images/icons.svg. */
    private final String icon;

    /** Something did not work, or money is running out. */
    public boolean isWarning() {
        return this == CARD_DECLINED || this == BUDGET_REACHED || this == SCHEDULE_FAILED || this == PLAN_UNPAID
                || this == SAVING_FAILED || this == EXCHANGE_FAILED;
    }
}
