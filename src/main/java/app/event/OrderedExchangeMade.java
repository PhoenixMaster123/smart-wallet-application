package app.event;

import java.util.UUID;

/** The rate was there that an exchange had waited for. The transaction says whether the money was exchanged. */
public record OrderedExchangeMade(UUID transactionId) {
}
