package app.job;

import app.pocket.service.SavingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** Puts money into pockets on the dates people have chosen. It can run any number of times: each date counts once. */
@Slf4j
@Component
public class SavingJob {

    private final SavingService savingService;

    @Autowired
    public SavingJob(SavingService savingService) {
        this.savingService = savingService;
    }

    /** As often as the others, and after them: what has to be paid comes before what is put aside. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(4)
    @Scheduled(cron = "0 15 * * * *")
    public void runToday() {
        run(LocalDate.now());
    }

    public void run(LocalDate today) {
        for (UUID id : savingService.findDue(today)) {
            try {
                boolean saved;
                do {
                    saved = savingService.saveNext(id, today);
                } while (saved);
            } catch (RuntimeException e) {
                // Still due, so the next run tries it again. The others must not wait for that.
                log.error("Nothing could be put into pocket {}", id, e);
            }
        }
    }
}
