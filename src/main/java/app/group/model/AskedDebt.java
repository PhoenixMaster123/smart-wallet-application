package app.group.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A request in a group that nobody has answered yet.
 *
 * @param amount in the currency of the group
 */
public record AskedDebt(UUID request, UUID debtor, UUID creditor, BigDecimal amount, LocalDateTime askedOn) {
}
