package app.card.model;

import app.transaction.model.TransactionCategory;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** The made-up shops where cards can be tried out. What is paid there gives analytics something to sort. */
@Getter
@AllArgsConstructor
public enum Shop {
    CORNER_MARKET("Corner Market", TransactionCategory.GROCERIES),
    NOODLE_HOUSE("Noodle House", TransactionCategory.RESTAURANTS),
    CITY_TRAM("City Tram", TransactionCategory.TRANSPORT),
    PAPER_AND_PEN("Paper & Pen", TransactionCategory.SHOPPING),
    CINEMA_LUMEN("Cinema Lumen", TransactionCategory.ENTERTAINMENT),
    LINDEN_PHARMACY("Linden Pharmacy", TransactionCategory.HEALTH),
    SKYLINE_TRAVEL("Skyline Travel", TransactionCategory.TRAVEL),
    TOWN_ENERGY("Town Energy", TransactionCategory.BILLS);

    private final String displayName;

    private final TransactionCategory category;
}
