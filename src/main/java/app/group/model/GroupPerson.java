package app.group.model;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Somebody in a group, without loading everything that belongs to them.
 *
 * @param member  the id that the addresses of the page have
 * @param id      the id of the person
 * @param balance what they get back, or owe if it is negative
 */
public record GroupPerson(UUID member, UUID id, String username, BigDecimal balance) {

    public boolean isEven() {
        return balance.signum() == 0;
    }

    public boolean isOwing() {
        return balance.signum() < 0;
    }
}
