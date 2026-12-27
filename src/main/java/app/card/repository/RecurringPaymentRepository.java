package app.card.repository;

import app.card.model.DuePayment;
import app.card.model.RecurringPayment;
import app.card.model.Shop;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RecurringPaymentRepository extends JpaRepository<RecurringPayment, UUID> {

    /** The next one first. */
    @Query("select payment from RecurringPayment payment"
            + " join fetch payment.card left join fetch payment.lastPayment"
            + " where payment.owner.id = :ownerId order by payment.nextDate, payment.createdOn")
    List<RecurringPayment> findAllOf(UUID ownerId);

    List<RecurringPayment> findAllByOwnerIdAndShopOrderByNextDate(UUID ownerId, Shop shop);

    @Query("select new app.card.model.DuePayment(payment.id, payment.card.id) from RecurringPayment payment"
            + " where payment.nextDate <= :today order by payment.nextDate, payment.createdOn")
    List<DuePayment> findDue(LocalDate today);

    /** Which card a shop charges by this contract. Empty for everybody but its owner. */
    @Query("select payment.card.id from RecurringPayment payment"
            + " where payment.id = :id and payment.owner.id = :ownerId")
    Optional<UUID> findCardIdOf(UUID id, UUID ownerId);

    /** The contract, locked until the transaction ends. Empty for everybody but its owner. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select payment from RecurringPayment payment where payment.id = :id and payment.owner.id = :ownerId")
    Optional<RecurringPayment> lockByIdAndOwnerId(UUID id, UUID ownerId);

    /** Every contract that charges one card, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select payment from RecurringPayment payment where payment.card.id = :cardId order by payment.id")
    List<RecurringPayment> lockAllByCardId(UUID cardId);

    /** Every contract of one person, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select payment from RecurringPayment payment where payment.owner.id = :ownerId order by payment.id")
    List<RecurringPayment> lockAllByOwnerId(UUID ownerId);
}
