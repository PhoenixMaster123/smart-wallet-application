package app.event;

import java.util.UUID;

/** A plan that costs something is about to be renewed, or to end. */
public record PlanDue(UUID subscriptionId) {
}
