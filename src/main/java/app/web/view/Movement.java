package app.web.view;

import app.transaction.model.Conversion;
import app.transaction.model.TransactionCategory;
import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

/** One transaction the way a page lists it: a title, what happened, an amount. */
@Value
@Builder
public class Movement {

    UUID id;

    /** The user's own wallet that the money left or arrived in. */
    String walletId;

    /** Another user's name for a transfer, otherwise what the money was for. */
    String title;

    /** "Sent", "Received", "Plan payment": read together with the title. */
    String action;

    /** What it counts for in analytics and budgets. */
    TransactionCategory category;

    /** "Bills", if somebody has put it there and the action does not say so. */
    String tag;

    /** The title is a person, so the row shows their initials, not an icon. */
    boolean person;

    /** A symbol in images/icons.svg. */
    String icon;

    BigDecimal amount;

    BigDecimal balanceLeft;

    Currency currency;

    boolean incoming;

    boolean failed;

    String failureReason;

    /** What the sender wrote to go with it. */
    String note;

    /** "Everyday •• 0421", only if a card was used. */
    String card;

    /** The other one of two who share the wallet, if it was them. */
    String madeBy;

    /** Only if the other side has another currency. */
    Conversion conversion;

    /** What the amount on the other side is: "You got", "Plan price". */
    String otherSide;

    LocalDateTime createdOn;

    /** What it is called on a page of its own. */
    public String getHeading() {
        if (!person) {
            return title;
        }
        if (title.equals(madeBy)) {
            return "%s by %s".formatted(action, title);
        }
        return "%s %s %s".formatted(failed ? "Transfer" : action, incoming ? "from" : "to", title);
    }

    /** Somebody else has sent it, because the other one had asked for it. */
    public boolean isRequested() {
        return person && incoming;
    }

    /** What to add to the action if somebody else has made it. Null if the title says already who that was. */
    public String getBy() {
        if (madeBy == null || person && title.equals(madeBy)) {
            return null;
        }
        return (isRequested() ? ", requested by " : " by ") + madeBy;
    }

    /** The currency that was given for another one, which the rate and the fee are about. */
    public Currency getPaidIn() {
        return incoming ? conversion.currency() : currency;
    }

    public Currency getArrivedIn() {
        return incoming ? currency : conversion.currency();
    }
}
