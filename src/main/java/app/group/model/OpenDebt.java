package app.group.model;

import app.request.model.PaymentChoice;

import java.math.BigDecimal;
import java.util.List;

/**
 * One of the payments that would settle a group, the way one person sees it.
 *
 * @param toPay   this person has to pay it
 * @param toGet   this person gets it
 * @param asked   the request for it that is still open, or null
 * @param choices the wallets of this person that it could come from or go to. None if it is between two others, or if
 *                the one who gets it cannot receive anything at the moment
 */
public record OpenDebt(GroupPerson from, GroupPerson to, BigDecimal amount, boolean toPay, boolean toGet,
                       AskedDebt asked, List<PaymentChoice> choices) {

    /** Whether there is a request for just this amount. */
    public boolean isAskedFor() {
        return asked != null && asked.amount().compareTo(amount) == 0;
    }
}
