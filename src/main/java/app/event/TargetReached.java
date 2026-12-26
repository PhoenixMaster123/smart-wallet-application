package app.event;

import java.util.UUID;

/** A pocket that was filled regularly has what it was meant to have, so that has ended. */
public record TargetReached(UUID pocketId) {
}
