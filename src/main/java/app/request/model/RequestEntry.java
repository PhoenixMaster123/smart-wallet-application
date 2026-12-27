package app.request.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

/**
 * A request the way one of its two people sees it.
 *
 * @param toPay  this person is the one who is asked
 * @param person the other one
 */
public record RequestEntry(UUID id, boolean toPay, String person, BigDecimal amount, Currency currency, String note,
                           PaymentRequestStatus status, LocalDateTime createdOn, LocalDateTime answeredOn,
                           UUID wallet) {

    /** How it ended. */
    public String getOutcome() {
        return switch (status) {
            case OPEN -> "Open";
            case PAID -> toPay ? "You paid" : "Paid";
            case DECLINED -> toPay ? "You declined" : "Declined";
            case CANCELLED -> toPay ? "Taken back" : "You cancelled";
        };
    }
}
