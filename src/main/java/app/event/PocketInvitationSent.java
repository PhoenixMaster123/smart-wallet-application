package app.event;

import java.util.UUID;

/** Somebody may save in a pocket of somebody else, if they want to. */
public record PocketInvitationSent(UUID memberId) {
}
