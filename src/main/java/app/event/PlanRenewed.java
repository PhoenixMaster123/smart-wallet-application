package app.event;

import java.util.UUID;

/** A plan was paid for once more. */
public record PlanRenewed(UUID subscriptionId, UUID transactionId) {
}
