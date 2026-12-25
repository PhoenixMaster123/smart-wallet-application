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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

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

        Optional<Subscription> currentActiveSubscriptionOpt =
                subscriptionRepository.findByStatusAndOwnerId(SubscriptionStatus.ACTIVE, user.getId());

        if (currentActiveSubscriptionOpt.isEmpty()) {
            throw new RuntimeException("User has no active subscription");
        }

        Subscription currentActiveSubscription = currentActiveSubscriptionOpt.get();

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
}
