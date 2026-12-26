package app.event;

import java.util.UUID;

/** Money was to be put into a pocket, but stayed where it was. The transaction says why. */
public record SavingFailed(UUID transactionId) {
}
