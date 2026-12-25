package app.event;

import java.util.UUID;

/** There is a new transaction, whether it succeeded or not. */
public record TransactionRecorded(UUID transactionId) {
}
