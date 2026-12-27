package app.job;

import app.card.model.DuePayment;
import app.card.service.RecurringPaymentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** Lets shops charge the cards that pay them regularly. It can run any number of times: each date counts once. */
@Slf4j
@Component
public class RecurringPaymentJob {

    private final RecurringPaymentService recurringService;

    @Autowired
    public RecurringPaymentJob(RecurringPaymentService recurringService) {
        this.recurringService = recurringService;
    }

    /** As often as the others, and before the savings: what has to be paid comes before what is put aside. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(3)
    @Scheduled(cron = "0 12 * * * *")
    public void runToday() {
        run(LocalDate.now());
    }

    public void run(LocalDate today) {
        for (DuePayment due : recurringService.findDue(today)) {
            try {
                boolean paid;
                do {
                    paid = recurringService.payNext(due, today);
                } while (paid);
            } catch (RuntimeException e) {
                // Still due, so the next run tries it again. The others must not wait for that.
                log.error("The card for recurring payment {} could not be charged", due.id(), e);
            }
        }
    }
}
