package app.event;

import app.group.model.GroupMember;

/** An invitation to a group is no longer open. If nothing came of it, the member is deleted. */
public record GroupInvitationEnded(GroupMember member, InvitationOutcome outcome) {
}
