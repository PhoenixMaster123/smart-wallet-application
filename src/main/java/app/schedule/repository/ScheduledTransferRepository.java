package app.schedule.repository;

import app.schedule.model.ScheduleEntry;
import app.schedule.model.ScheduledTransfer;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ScheduledTransferRepository extends JpaRepository<ScheduledTransfer, UUID> {

    /** What the page shows, without loading everybody the money goes to. */
    String ENTRIES = """
            select new app.schedule.model.ScheduleEntry(transfer.id, recipient.username,
                transfer.amount, wallet.currency, transfer.note,
                transfer.frequency, transfer.nextDate, transfer.paused,
                payment.id, payment.status, payment.createdOn, payment.failureReason)
            from ScheduledTransfer transfer
            join transfer.recipient recipient join transfer.wallet wallet left join transfer.lastPayment payment
            where transfer.owner.id = :ownerId
            """;

    /** The next one first, and those that are paused at the end. */
    @Query(ENTRIES + " and transfer.nextDate is not null"
            + " order by transfer.paused, transfer.nextDate, transfer.createdOn")
    List<ScheduleEntry> findComingUp(UUID ownerId);

    @Query(ENTRIES + " and transfer.nextDate is null order by payment.createdOn desc")
    List<ScheduleEntry> findDone(UUID ownerId, Limit limit);

    @Query("select transfer.id from ScheduledTransfer transfer"
            + " where transfer.nextDate <= :today and transfer.paused = false"
            + " order by transfer.nextDate, transfer.createdOn")
    List<UUID> findDue(LocalDate today);

    /** What this person sends from that wallet, also if it was to be made once and is done. */
    @Query("select transfer.id from ScheduledTransfer transfer"
            + " where transfer.wallet.id = :walletId and transfer.owner.id = :ownerId order by transfer.id")
    List<UUID> findIdsFrom(UUID walletId, UUID ownerId);

    /** Those of one person, and those of others that will send them something, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transfer from ScheduledTransfer transfer where transfer.owner.id = :userId"
            + " or (transfer.recipient.id = :userId and transfer.nextDate is not null) order by transfer.id")
    List<ScheduledTransfer> lockAllAround(UUID userId);

    /** The transfer, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transfer from ScheduledTransfer transfer where transfer.id = :id")
    Optional<ScheduledTransfer> lockById(UUID id);

    /** The same for its owner. Empty for everybody else. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transfer from ScheduledTransfer transfer where transfer.id = :id and transfer.owner.id = :ownerId")
    Optional<ScheduledTransfer> lockByIdAndOwnerId(UUID id, UUID ownerId);
}
