package app.job;

import app.schedule.service.ScheduledTransferService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** Makes the scheduled transfers that are due. It can run any number of times: each date is paid once. */
@Slf4j
@Component
public class ScheduledTransferJob {

    private final ScheduledTransferService scheduleService;

    @Autowired
    public ScheduledTransferJob(ScheduledTransferService scheduleService) {
        this.scheduleService = scheduleService;
    }

    /** Soon after midnight, and again every hour and at the start in case the application was down then. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(1)
    @Scheduled(cron = "0 5 * * * *")
    public void runToday() {
        run(LocalDate.now());
    }

    public void run(LocalDate today) {
        for (UUID id : scheduleService.findDue(today)) {
            try {
                boolean paid;
                do {
                    paid = scheduleService.payNext(id, today);
                } while (paid);
            } catch (RuntimeException e) {
                // Still due, so the next run tries it again. The others must not wait for that.
                log.error("Scheduled transfer {} could not be made", id, e);
            }
        }
    }
}
