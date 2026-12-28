package app.exchange.repository;

import app.exchange.model.ExchangeOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ExchangeOrderRepository extends JpaRepository<ExchangeOrder, UUID> {

    List<ExchangeOrder> findAllByOwnerIdOrderByCreatedOnDesc(UUID ownerId);

    List<ExchangeOrder> findAllByOrderByCreatedOn();

    @Query("select waiting.id from ExchangeOrder waiting where waiting.owner.id = :ownerId order by waiting.id")
    List<UUID> findIdsOf(UUID ownerId);

    /** What this person exchanges from that wallet or into it. */
    @Query("select waiting.id from ExchangeOrder waiting where waiting.owner.id = :ownerId"
            + " and (waiting.fromWallet.id = :walletId or waiting.toWallet.id = :walletId) order by waiting.id")
    List<UUID> findIdsWith(UUID walletId, UUID ownerId);

    /** Whoever comes second waits, and then finds that it is gone. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ExchangeOrder> findWithLockById(UUID id);

    /** The same for its owner. Empty for everybody else. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ExchangeOrder> findWithLockByIdAndOwnerId(UUID id, UUID ownerId);

    /** Every order of one person, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select waiting from ExchangeOrder waiting where waiting.owner.id = :ownerId order by waiting.id")
    List<ExchangeOrder> lockAllByOwnerId(UUID ownerId);
}
