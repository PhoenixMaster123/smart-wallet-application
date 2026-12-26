package app.analytics.model;

import app.transaction.model.Transaction;

import java.math.BigDecimal;
import java.util.List;

/**
 * What somebody has paid to and got from one person or shop.
 *
 * @param name     who that is
 * @param person   another user, not a shop
 * @param paid     in euros, like what was received
 * @param payments how many there were, without those that failed
 * @param mixed    whether some of them were in another currency than euros
 * @param others   the latest ones besides the one it is about, also failed ones
 */
public record Dealings(String name, boolean person, BigDecimal paid, BigDecimal received, int payments,
                       boolean mixed, List<Transaction> others) {
}
