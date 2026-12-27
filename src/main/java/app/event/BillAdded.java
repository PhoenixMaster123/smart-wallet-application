package app.event;

import java.util.UUID;

/** There is a new entry in a group, also if it only settles something. */
public record BillAdded(UUID billId) {
}
