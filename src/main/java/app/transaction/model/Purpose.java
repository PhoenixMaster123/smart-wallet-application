package app.transaction.model;

import lombok.Builder;

/**
 * What money was moved for. Only the description is always there.
 *
 * @param counterparty who it went to or came from, if it was not the platform
 * @param note         what the sender wrote to go with it
 */
@Builder
public record Purpose(String description, TransactionCategory category, String counterparty, String note) {

    public static Purpose of(String description) {
        return new Purpose(description, null, null, null);
    }
}
