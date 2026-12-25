package app.event;

import java.util.UUID;

/** Somebody was asked for money. */
public record RequestSent(UUID requestId) {
}
