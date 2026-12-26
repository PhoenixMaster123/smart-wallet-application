package app.job;

import app.exchange.client.EuropeanCentralBankClient;
import app.exchange.client.dto.DailyRates;
import app.exchange.service.ExchangeRates;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty("exchange.live")
public class ExchangeRatesJob {

    private final EuropeanCentralBankClient centralBank;
    private final ExchangeRates exchangeRates;

    @Autowired
    public ExchangeRatesJob(EuropeanCentralBankClient centralBank, ExchangeRates exchangeRates) {
        this.centralBank = centralBank;
        this.exchangeRates = exchangeRates;
    }

    /**
     * At the start before {@link ScheduledTransferJob}, so that transfers which are
     * overdue are not converted with old rates, and every hour in case the bank
     * could not be reached.
     */
    @EventListener(ApplicationStartedEvent.class)
    @Scheduled(cron = "0 20 * * * *")
    public void update() {
        try {
            DailyRates latest = DailyRates.read(centralBank.getDailyRates());
            if (exchangeRates.update(latest.date(), latest.perEuro())) {
                log.info("Exchange rates of {} are in use now", latest.date());
            }
        } catch (RuntimeException e) {
            // Nothing depends on it, and the next run tries it again
            log.warn("Exchange rates of {} stay in use, as newer ones could not be loaded: {}",
                    exchangeRates.getDate(), e.toString());
        }
    }
}
