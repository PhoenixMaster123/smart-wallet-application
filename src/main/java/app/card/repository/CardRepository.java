package app.card.repository;

import app.card.model.Card;
import app.card.model.CardStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CardRepository extends JpaRepository<Card, UUID> {

    List<Card> findAllByOwnerIdOrderByCreatedOn(UUID ownerId);

    int countByOwnerIdAndStatusNot(UUID ownerId, CardStatus status);

    /** The cards of this person that pay from that wallet. */
    @Query("select card.id from Card card where card.wallet.id = :walletId and card.owner.id = :ownerId"
            + " order by card.id")
    List<UUID> findIdsFor(UUID walletId, UUID ownerId);

    /** Every card of one person, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select card from Card card where card.owner.id = :ownerId order by card.id")
    List<Card> lockAllByOwnerId(UUID ownerId);

    /** The card, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select card from Card card where card.id = :id")
    Optional<Card> lockById(UUID id);

    /** The same for its owner. Empty for everybody else. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select card from Card card where card.id = :id and card.owner.id = :ownerId")
    Optional<Card> lockByIdAndOwnerId(UUID id, UUID ownerId);
}
