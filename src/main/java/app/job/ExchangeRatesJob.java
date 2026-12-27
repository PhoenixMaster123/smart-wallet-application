package app.job;

import app.exchange.client.EuropeanCentralBankClient;
import app.exchange.client.dto.DailyRates;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.ExchangeRates;
import app.exchange.service.RateAlertService;
import app.exchange.service.RateHistory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Slf4j
@Component
@ConditionalOnProperty("exchange.live")
public class ExchangeRatesJob {

    private final EuropeanCentralBankClient centralBank;
    private final ExchangeRates exchangeRates;
    private final RateHistory rateHistory;
    private final RateAlertService alertService;
    private final ExchangeOrderService orderService;

    @Autowired
    public ExchangeRatesJob(EuropeanCentralBankClient centralBank, ExchangeRates exchangeRates,
                            RateHistory rateHistory, RateAlertService alertService,
                            ExchangeOrderService orderService) {
        this.centralBank = centralBank;
        this.exchangeRates = exchangeRates;
        this.rateHistory = rateHistory;
        this.alertService = alertService;
        this.orderService = orderService;
    }

    /**
     * At the start before {@link ScheduledTransferJob}, so that transfers which are
     * overdue are not converted with old rates, and every hour in case the bank
     * could not be reached.
     */
    @EventListener(ApplicationStartedEvent.class)
    @Scheduled(cron = "0 20 * * * *")
    public void update() {
        // If the bank does not answer now, there is no use in asking for the next file
        if (updateRates() && rateHistory.isOutdated()) {
            updateHistory();
        }
        alertService.getReached().forEach(this::tell);
        orderService.getReached().forEach(this::exchange);
    }

    /** @return whether the bank has answered */
    private boolean updateRates() {
        try {
            DailyRates latest = DailyRates.read(centralBank.getDailyRates());
            if (exchangeRates.update(latest.date(), latest.perEuro())) {
                log.info("Exchange rates of {} are in use now", latest.date());
            }
            return true;
        } catch (RuntimeException e) {
            // Nothing depends on it, and the next run tries it again
            log.warn("Exchange rates of {} stay in use, as newer ones could not be loaded: {}",
                    exchangeRates.getDate(), e.toString());
            return false;
        }
    }

    private void updateHistory() {
        try {
            rateHistory.replace(DailyRates.readAll(centralBank.getRecentRates()));
        } catch (RuntimeException e) {
            // The exchange page only shows a chart less
            log.warn("The exchange rates of the last months could not be loaded: {}", e.toString());
        }
    }

    private void tell(UUID alertId) {
        try {
            alertService.tell(alertId);
        } catch (RuntimeException e) {
            log.error("Rate alert {} could not be told and is tried again", alertId, e);
        }
    }

    private void exchange(UUID orderId) {
        try {
            orderService.carryOut(orderId);
        } catch (RuntimeException e) {
            log.error("Exchange order {} could not be carried out and is tried again", orderId, e);
        }
    }
}
