package app.event;

import app.schedule.model.Frequency;

import java.util.UUID;

/** A shop has charged a card by itself, as often as it was agreed. */
public record ShopCharged(UUID transactionId, Frequency frequency) {
}
