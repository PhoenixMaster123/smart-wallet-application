package app.event;

import app.group.model.BillShare;
import app.group.model.GroupBill;
import app.user.model.User;

import java.util.List;

/** Somebody has taken an entry out of a group, so it is no longer in the database. */
public record BillRemoved(GroupBill bill, List<BillShare> shares, User by) {
}
