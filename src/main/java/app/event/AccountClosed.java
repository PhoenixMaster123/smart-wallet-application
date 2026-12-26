package app.event;

import java.util.UUID;

/** Somebody has closed their account. Whoever keeps something for them deletes it before the transaction ends. */
public record AccountClosed(UUID userId) {
}
