package app.event;

import java.util.UUID;

/** A request for money was paid, declined or taken back, so it waits for nobody any more. */
public record RequestAnswered(UUID requestId) {
}
