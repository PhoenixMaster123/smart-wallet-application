package app.job;

import app.subscription.service.PlanRenewalService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** Renews and ends the plans whose time is over. It can run any number of times: each period is paid once. */
@Slf4j
@Component
public class PlanRenewalJob {

    private final PlanRenewalService renewalService;

    @Autowired
    public PlanRenewalJob(PlanRenewalService renewalService) {
        this.renewalService = renewalService;
    }

    /** Soon after midnight, and again every hour and at the start in case the application was down then. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(2)
    @Scheduled(cron = "0 10 * * * *")
    public void runToday() {
        run(LocalDate.now());
    }

    public void run(LocalDate today) {
        for (UUID id : renewalService.findDue(today)) {
            try {
                renewalService.bringUpToDate(id, today);
            } catch (RuntimeException e) {
                // Still due, so the next run tries it again. The others must not wait for that.
                log.error("Plan {} could not be renewed", id, e);
            }
        }
    }
}
