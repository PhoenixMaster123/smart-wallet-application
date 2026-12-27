package app.group.model;

import java.util.UUID;

/** Who is behind a member of a group, without loading everything that belongs to them. */
public record MemberName(UUID member, UUID person, String username, boolean joined) {
}
