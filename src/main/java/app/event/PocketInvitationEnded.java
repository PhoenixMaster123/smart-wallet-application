package app.event;

import app.pocket.model.PocketMember;

/** An invitation is no longer open. If nothing came of it, the member is deleted. */
public record PocketInvitationEnded(PocketMember member, InvitationOutcome outcome) {
}
