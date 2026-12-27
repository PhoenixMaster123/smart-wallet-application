package app.group.model;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;

/**
 * One line in the list of somebody's groups.
 *
 * @param people  how many have joined
 * @param balance what this person gets back there, or owes if it is negative
 */
public record GroupEntry(UUID id, String name, Currency currency, long people, BigDecimal balance) {

    public GroupEntry with(BigDecimal known) {
        return new GroupEntry(id, name, currency, people, known);
    }

    public boolean isEven() {
        return balance.signum() == 0;
    }

    public boolean isOwing() {
        return balance.signum() < 0;
    }
}
