package app.group.model;

import java.util.List;

/**
 * Some of the bills of a group, the latest first.
 *
 * @param page  beginning with 1
 * @param pages how many there are
 */
public record BillPage(List<BillEntry> bills, int page, int pages) {
}
