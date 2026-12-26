package app.subscription.service;

import app.exception.RejectedException;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionStatus;
import app.subscription.model.SubscriptionType;
import app.subscription.repository.SubscriptionRepository;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import app.wallet.service.WalletService;
import app.web.dto.UpgradeRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Service
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;
    private final WalletService walletService;

    @Autowired
    public SubscriptionService(SubscriptionRepository subscriptionRepository, WalletService walletService) {
        this.subscriptionRepository = subscriptionRepository;
        this.walletService = walletService;
    }

    public Subscription createDefaultSubscription(User user) {

        Subscription subscription = Subscription.builder()
                .owner(user)
                .status(SubscriptionStatus.ACTIVE)
                .period(SubscriptionPeriod.MONTHLY)
                .type(SubscriptionType.DEFAULT)
                .price(BigDecimal.ZERO)
                .renewalAllowed(true)
                .createdOn(LocalDateTime.now())
                .expiryOn(LocalDateTime.now().plusMonths(1))
                .build();

        return subscriptionRepository.save(subscription);
    }

    // One transaction, so a wallet is never charged for a plan that was not saved.
    @Transactional
    public Transaction upgrade(User user, UpgradeRequest upgradeRequest, SubscriptionType subscriptionType) {

        Subscription currentActiveSubscription = lockActive(user);

        BigDecimal subscriptionPrice = subscriptionType.priceFor(upgradeRequest.getPeriod());

        if (subscriptionPrice.signum() > 0 && currentActiveSubscription.getType() == subscriptionType
                && currentActiveSubscription.getPeriod() == upgradeRequest.getPeriod()) {
            throw new RejectedException("period", "You already have the %s plan. Nothing was charged."
                    .formatted(subscriptionType.getDisplayName()));
        }

        String chargeDescription = "Upgrade request for %s %s".formatted(upgradeRequest.getPeriod(), subscriptionType);

        Transaction chargeResultTransaction = walletService.withdrawal(user, upgradeRequest.getWalletId(),
                subscriptionPrice, chargeDescription);

        if (chargeResultTransaction.getStatus() == TransactionStatus.FAILED) {
            return chargeResultTransaction;
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiryOn;

        if (upgradeRequest.getPeriod() == SubscriptionPeriod.MONTHLY) {
            expiryOn =  now.plusMonths(1).truncatedTo(ChronoUnit.DAYS);
        } else {
            expiryOn = now.plusYears(1).truncatedTo(ChronoUnit.DAYS);
        }

        Subscription newActiveSubscription = Subscription.builder()
                .owner(user)
                .status(SubscriptionStatus.ACTIVE)
                .period(upgradeRequest.getPeriod())
                .type(subscriptionType)
                .price(subscriptionPrice)
                .renewalAllowed(upgradeRequest.getPeriod() == SubscriptionPeriod.MONTHLY)
                .createdOn(now)
                .expiryOn(expiryOn)
                .build();

        currentActiveSubscription.setStatus(SubscriptionStatus.COMPLETED);
        currentActiveSubscription.setExpiryOn(now);

        subscriptionRepository.save(currentActiveSubscription);
        subscriptionRepository.save(newActiveSubscription);

        return chargeResultTransaction;
    }

    /** Ends the plan of the user now, whatever is left of the time that was paid for. */
    @Transactional
    public Subscription switchToFree(User user) {

        Subscription plan = lockActive(user);

        if (plan.getType() == SubscriptionType.DEFAULT) {
            throw new RejectedException("You have the %s plan already."
                    .formatted(SubscriptionType.DEFAULT.getDisplayName()));
        }

        end(plan);

        return createDefaultSubscription(user);
    }

    /** For somebody who leaves, so no other plan follows. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endFor(User user) {
        end(lockActive(user));
    }

    private void end(Subscription plan) {
        plan.setStatus(SubscriptionStatus.COMPLETED);
        plan.setExpiryOn(LocalDateTime.now());
        subscriptionRepository.save(plan);
    }

    /** There is none only for a moment, while the renewal or a click in another tab replaces it. */
    private Subscription lockActive(User user) {
        return subscriptionRepository.findByStatusAndOwnerId(SubscriptionStatus.ACTIVE, user.getId())
                .orElseThrow(() -> new RejectedException("Your plan has just changed. Nothing was charged."));
    }
}
