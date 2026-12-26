package app.exchange.service;

import app.event.AccountClosed;
import app.event.RateReached;
import app.exception.RejectedException;
import app.exchange.model.RateAlert;
import app.exchange.repository.RateAlertRepository;
import app.user.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

/** Tells people once when an exchange rate gets to where they want it. */
@Service
public class RateAlertService {

    private static final int LIMIT = 10;

    private final RateAlertRepository alertRepository;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public RateAlertService(RateAlertRepository alertRepository, ExchangeRates exchangeRates,
                            ApplicationEventPublisher eventPublisher) {
        this.alertRepository = alertRepository;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    /** The newest first. */
    public List<RateAlert> getAll(UUID userId) {
        return alertRepository.findAllByOwnerIdOrderByCreatedOnDesc(userId).stream()
                .filter(this::isOnOffer)
                .toList();
    }

    /** Waits for the rate to rise or to fall, whichever takes it there from where it is now. */
    @Transactional
    public RateAlert create(User user, Currency from, Currency to, BigDecimal target) {

        if (from.equals(to)) {
            throw new RejectedException("Choose two wallets with different currencies.");
        }

        BigDecimal now = exchangeRates.rate(from, to);
        RateAlert alert = RateAlert.builder()
                .owner(user)
                .fromCurrency(from)
                .toCurrency(to)
                .target(target)
                .rising(target.compareTo(now) > 0)
                .createdOn(LocalDateTime.now())
                .build();

        // The page shows fewer digits than there are
        if (alert.isReachedAt(now) || target.compareTo(ExchangeRates.shorten(now)) == 0) {
            throw new RejectedException("rate", "That is the rate right now");
        }

        List<RateAlert> existing = getAll(user.getId());
        if (existing.stream().anyMatch(alert::isLike)) {
            throw new RejectedException("rate", "You will be told about this one already");
        }
        if (existing.size() >= LIMIT) {
            throw new RejectedException("rate", "You can have %d alerts. Delete one of them first.".formatted(LIMIT));
        }

        return alertRepository.save(alert);
    }

    /** One that is gone already is no mistake: maybe the rate was faster. */
    @Transactional
    public void delete(UUID userId, UUID alertId) {
        alertRepository.findByIdAndOwnerId(alertId, userId).ifPresent(alertRepository::delete);
    }

    @EventListener
    public void on(AccountClosed event) {
        alertRepository.deleteAllByOwnerId(event.userId());
    }

    /** Those whose rate is there now. */
    public List<UUID> getReached() {
        return alertRepository.findAll().stream()
                .filter(this::isOnOffer)
                .filter(alert -> alert.isReachedAt(rateFor(alert)))
                .map(RateAlert::getId)
                .toList();
    }

    /** Deletes the alert and tells its owner. Both happen, or none of it, so nobody is told twice. */
    @Transactional
    public void tell(UUID alertId) {
        alertRepository.findWithLockById(alertId).ifPresent(alert -> {
            eventPublisher.publishEvent(new RateReached(alert, rateFor(alert)));
            alertRepository.delete(alert);
        });
    }

    /** The configuration can take a currency away. Its alerts rest until it comes back. */
    private boolean isOnOffer(RateAlert alert) {
        return exchangeRates.getCurrencies().containsAll(List.of(alert.getFromCurrency(), alert.getToCurrency()));
    }

    private BigDecimal rateFor(RateAlert alert) {
        return exchangeRates.rate(alert.getFromCurrency(), alert.getToCurrency());
    }
}
