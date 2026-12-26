package app.subscription.service;

import app.event.PlanDue;
import app.event.PlanEnded;
import app.event.PlanRenewed;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.subscription.model.NextPayment;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionStatus;
import app.subscription.repository.SubscriptionRepository;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What happens to a plan when the time is over that was paid for: it is paid
 * again from the main wallet, or it ends. Nobody is charged without having been
 * told some days before. A plan is always locked before the wallet that pays for it.
 */
@Service
public class PlanRenewalService {

    /** At least so many days before, so there is time to do something about it. */
    private static final int NOTICE_DAYS = 3;

    private static final String RENEWAL_DESCRIPTION_FORMAT = "Renewal of %s %s";

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionService subscriptionService;
    private final WalletService walletService;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public PlanRenewalService(SubscriptionRepository subscriptionRepository, SubscriptionService subscriptionService,
                              WalletService walletService, ExchangeRates exchangeRates,
                              ApplicationEventPublisher eventPublisher) {
        this.subscriptionRepository = subscriptionRepository;
        this.subscriptionService = subscriptionService;
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    public Subscription getById(UUID id) {
        return subscriptionRepository.findById(id).orElseThrow();
    }

    public NextPayment getNextPayment(Subscription plan) {

        Wallet wallet = plan.getOwner().getMainWallet();

        return new NextPayment(plan.getPrice(), wallet, exchangeRates.price(plan.getPrice(), wallet.getCurrency()));
    }

    /** The plans whose last day is close or has passed. */
    public List<UUID> findDue(LocalDate today) {
        return subscriptionRepository.findExpiringBefore(today.plusDays(NOTICE_DAYS + 1).atStartOfDay());
    }

    /** Tells its owner about the last day of a plan and, once that has come, renews or ends it. */
    @Transactional
    public void bringUpToDate(UUID id, LocalDate today) {

        Subscription plan = subscriptionRepository.lockById(id).orElseThrow();
        LocalDate day = plan.getExpiryOn().toLocalDate();
        LocalDate earliest = today.plusDays(NOTICE_DAYS);

        if (plan.getStatus() != SubscriptionStatus.ACTIVE || day.isAfter(earliest)) {
            // Somebody else was faster
            return;
        }

        if (!plan.getOwner().isActive()) {
            // They could do nothing about it, so they are told once they are back
            plan.setAnnouncedFor(null);
            subscriptionRepository.save(plan);
        } else if (!day.equals(plan.getAnnouncedFor())) {
            announce(plan, earliest);
        } else if (!day.isAfter(today)) {
            if (plan.isRenewalAllowed()) {
                renew(plan, today);
            } else {
                end(plan, SubscriptionStatus.COMPLETED, today, null);
            }
        }
    }

    /** If this comes late, the last day waits for it. */
    private void announce(Subscription plan, LocalDate day) {

        plan.setExpiryOn(day.atStartOfDay());
        plan.setAnnouncedFor(day);
        // What they are told is what they will pay
        plan.setPrice(plan.getType().priceFor(plan.getPeriod()));
        subscriptionRepository.save(plan);

        eventPublisher.publishEvent(new PlanDue(plan.getId()));
    }

    private void renew(Subscription plan, LocalDate today) {

        User owner = plan.getOwner();
        Transaction payment = walletService.chargePrice(owner, owner.getMainWallet().getId(), plan.getPrice(),
                Purpose.builder()
                        .description(RENEWAL_DESCRIPTION_FORMAT.formatted(plan.getPeriod(), plan.getType()))
                        .category(TransactionCategory.SUBSCRIPTION)
                        .build());

        if (payment.getStatus() == TransactionStatus.FAILED) {
            end(plan, SubscriptionStatus.TERMINATED, today, payment.getId());
            return;
        }

        plan.setExpiryOn(plan.getPeriod().after(today).atStartOfDay());
        subscriptionRepository.save(plan);

        eventPublisher.publishEvent(new PlanRenewed(plan.getId(), payment.getId()));
    }

    private void end(Subscription plan, SubscriptionStatus status, LocalDate today, UUID failedPayment) {

        plan.setStatus(status);
        plan.setExpiryOn(today.atStartOfDay());
        subscriptionRepository.save(plan);
        subscriptionService.createDefaultSubscription(plan.getOwner());

        eventPublisher.publishEvent(new PlanEnded(plan.getId(), failedPayment));
    }

    /** Whether the plan is paid again on its last day or ends then. Until that day nothing changes. */
    @Transactional
    public Subscription setRenewal(User user, boolean renewal) {

        Subscription plan = subscriptionRepository.findByStatusAndOwnerId(SubscriptionStatus.ACTIVE, user.getId())
                .filter(current -> !current.isFree())
                .orElseThrow(() -> new RejectedException("Your plan is free, so it just goes on."));

        plan.setRenewalAllowed(renewal);

        return subscriptionRepository.save(plan);
    }
}
