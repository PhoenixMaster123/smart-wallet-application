package app.group.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** What an entry of a group stands for. All but the first one settle what somebody owes somebody else. */
@Getter
@AllArgsConstructor
public enum BillKind {

    /** Something that was bought for several people. */
    BILL("Paid", "receipt-text"),

    /** Paid through the application, so there is a payment for it that cannot be taken back. */
    PAID("Settled", "circle-check"),

    /** Paid in another way, for example in cash. Whoever has got the money has said so. */
    CASH("Marked as paid", "coins"),

    /** Can no longer be paid, because one of the two has closed their account. */
    WRITTEN_OFF("Written off", "ban");

    private final String label;
    private final String icon;

    public boolean isSettlement() {
        return this != BILL;
    }
}
