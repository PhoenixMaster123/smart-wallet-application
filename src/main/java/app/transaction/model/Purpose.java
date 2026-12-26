package app.transaction.model;

import lombok.Builder;

import java.util.UUID;

/**
 * What money was moved for. Only the description is always there.
 *
 * @param counterparty who it went to or came from, if it was not the platform
 * @param note         what the sender wrote to go with it
 * @param conversion   what it was on the other side, if that has another currency
 * @param card         what it was paid with, if that was a card
 */
@Builder(toBuilder = true)
public record Purpose(String description, TransactionCategory category, String counterparty, String note,
                      Conversion conversion, CardUsed card, UUID roundUpOf) {

    public static Purpose of(String description) {
        return new Purpose(description, null, null, null, null, null, null);
    }

    /** What somebody typed as a note, or null if there was nothing in it. */
    public static String noteOf(String typed) {
        return typed == null || typed.isBlank() ? null : typed.strip();
    }
}
