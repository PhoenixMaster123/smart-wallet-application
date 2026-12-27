package app.card.model;

import java.util.UUID;

/** A recurring payment whose day has come, and the card that has to be locked before it. */
public record DuePayment(UUID id, UUID cardId) {
}
