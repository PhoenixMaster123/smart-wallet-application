package app.event;

import java.util.UUID;

/** Somebody may join a group that shares its bills, if they want to. */
public record GroupInvitationSent(UUID memberId) {
}
