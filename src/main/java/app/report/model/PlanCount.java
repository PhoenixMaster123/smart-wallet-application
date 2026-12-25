package app.report.model;

import app.subscription.model.SubscriptionType;

/** How many people are on a plan. */
public record PlanCount(SubscriptionType plan, long people) {
}
