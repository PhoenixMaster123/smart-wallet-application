package app.event;

import java.util.UUID;

/** A transfer came to its date. The transaction says whether the money was sent. */
public record ScheduledTransferMade(UUID transactionId) {
}
