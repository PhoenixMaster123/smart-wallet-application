package app.event;

import app.pocket.model.PocketMember;

/** Somebody no longer saves in a pocket of somebody else. If nothing of theirs is in it, the member is deleted. */
public record PocketMemberLeft(PocketMember member) {
}
