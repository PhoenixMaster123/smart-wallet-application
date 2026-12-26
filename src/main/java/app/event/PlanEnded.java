package app.event;

import java.util.UUID;

/**
 * The time is over that was paid for.
 *
 * @param transactionId the payment for more of it that failed, or null if there was to be none
 */
public record PlanEnded(UUID subscriptionId, UUID transactionId) {
}
