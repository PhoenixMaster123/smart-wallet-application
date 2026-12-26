package app.event;

import app.schedule.model.ScheduledTransfer;

/** A scheduled transfer is deleted because the one who would get the money has left. */
public record ScheduleEnded(ScheduledTransfer transfer) {
}
