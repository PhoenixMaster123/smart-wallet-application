package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;

/** What kind of movement a transaction is. */
@Getter
@AllArgsConstructor
public enum TransactionCategory {
    TRANSFER("Transfers", "send", null, "Transfer ", false),
    SUBSCRIPTION("Subscriptions", "crown", "Plan payment", "Upgrade request for", false),
    TOP_UP("Top-ups", "plus", "Money added", "Top-up", false),

    EXCHANGE("Exchanges", "repeat", "Exchange", null, true),
    OWN_WALLETS("Own wallets", "arrow-left-right", "Between your wallets", null, true),
    POCKET("Pockets", "piggy-bank", "Pocket", null, true),
    ROUND_UP("Round-ups", "coins", "Round-up", null, true),

    // What was bought with a card
    GROCERIES("Groceries", "shopping-cart", "Groceries", null, false),
    RESTAURANTS("Restaurants", "utensils", "Restaurants", null, false),
    TRANSPORT("Transport", "train-front", "Transport", null, false),
    SHOPPING("Shopping", "shopping-bag", "Shopping", null, false),
    ENTERTAINMENT("Entertainment", "clapperboard", "Entertainment", null, false),
    HEALTH("Health", "heart-pulse", "Health", null, false),
    TRAVEL("Travel", "plane", "Travel", null, false),
    BILLS("Bills", "zap", "Bills", null, false),

    OTHER("Other", "receipt-text", null, null, false);

    private final String label;

    /** A symbol in images/icons.svg. */
    private final String icon;

    /** What every row of this kind says, if there is such a thing. */
    private final String wording;

    /** How the descriptions begin. Older transactions were stored without a category, and this tells it. */
    private final String descriptionStart;

    /** The money stays with the same person, so it was neither earned nor spent. */
    private final boolean internal;

    /** Whether it can cost money, so that somebody may want to spend less on it. */
    public boolean isSpending() {
        return !internal && this != TOP_UP;
    }

    /** What kind of movement it is. */
    public static TransactionCategory of(Transaction transaction) {
        return of(transaction.getCategory(), transaction.getDescription());
    }

    /** What it counts for: what its owner has chosen, or else what kind of movement it is. */
    public static TransactionCategory countedFor(Transaction transaction) {
        return transaction.getChosenCategory() != null ? transaction.getChosenCategory() : of(transaction);
    }

    /** Everything that money can be spent on. */
    public static List<TransactionCategory> spending() {
        return Arrays.stream(values()).filter(TransactionCategory::isSpending).toList();
    }

    /** @param category null in older transactions, which are recognised by their description */
    public static TransactionCategory of(TransactionCategory category, String description) {
        if (category != null) {
            return category;
        }

        for (TransactionCategory known : values()) {
            if (known.descriptionStart != null && description != null
                    && description.startsWith(known.descriptionStart)) {
                return known;
            }
        }
        return OTHER;
    }
}
