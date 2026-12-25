package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** What kind of movement a transaction is. */
@Getter
@AllArgsConstructor
public enum TransactionCategory {
    TRANSFER("Transfers", "send", null, "Transfer "),
    SUBSCRIPTION("Subscriptions", "crown", "Plan payment", "Upgrade request for"),
    TOP_UP("Top-ups", "plus", "Money added", "Top-up"),
    OTHER("Other", "receipt-text", null, null);

    private final String label;

    /** A symbol in images/icons.svg. */
    private final String icon;

    /** What every row of this kind says, if there is such a thing. */
    private final String wording;

    /** How the descriptions begin. Older transactions were stored without a category, and this tells it. */
    private final String descriptionStart;

    public static TransactionCategory of(Transaction transaction) {
        if (transaction.getCategory() != null) {
            return transaction.getCategory();
        }

        for (TransactionCategory category : values()) {
            if (category.descriptionStart != null && transaction.getDescription() != null
                    && transaction.getDescription().startsWith(category.descriptionStart)) {
                return category;
            }
        }
        return OTHER;
    }
}
