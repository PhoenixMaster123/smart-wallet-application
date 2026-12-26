package app.subscription.repository;

import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    /** Locked until the transaction ends, so two switches at once cannot leave two active plans. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Subscription> findByStatusAndOwnerId(SubscriptionStatus subscriptionStatus, UUID id);

    /** The plan, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select subscription from Subscription subscription where subscription.id = :id")
    Optional<Subscription> lockById(UUID id);

    /** The plans that cost something and are over before that moment. */
    @Query("select subscription.id from Subscription subscription"
            + " where subscription.status = app.subscription.model.SubscriptionStatus.ACTIVE"
            + " and subscription.price > 0 and subscription.expiryOn < :moment"
            + " order by subscription.expiryOn, subscription.createdOn")
    List<UUID> findExpiringBefore(LocalDateTime moment);
}
