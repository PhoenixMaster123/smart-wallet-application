package app.transaction.repository;

import app.transaction.model.Transaction;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TransactionRepository
        extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    List<Transaction> findAllByOwnerId(UUID userId);

    List<Transaction> findAllByOwnerIdAndCreatedOnGreaterThanEqual(UUID userId, LocalDateTime from);

    List<Transaction> findByOwnerIdOrderByCreatedOnDesc(UUID userId, Limit limit);

    /** @param wallet the id of one of the owner's wallets, on either side of the movement */
    @Query("""
            select transaction from Transaction transaction
            where transaction.owner.id = :ownerId and (transaction.sender = :wallet or transaction.receiver = :wallet)
            order by transaction.createdOn desc""")
    List<Transaction> findLatestByWallet(UUID ownerId, String wallet, Limit limit);

    /** What came into one of the owner's wallets or left it in that time, the oldest first. */
    @Query("""
            select transaction from Transaction transaction
            where transaction.owner.id = :ownerId and (transaction.sender = :wallet or transaction.receiver = :wallet)
                and transaction.status = app.transaction.model.TransactionStatus.SUCCEEDED
                and transaction.createdOn >= :from and transaction.createdOn < :before
            order by transaction.createdOn""")
    List<Transaction> findSettled(UUID ownerId, String wallet, LocalDateTime from, LocalDateTime before);

    /** What has come into that wallet since then, less what has left it. */
    @Query("""
            select coalesce(sum(case when transaction.type = app.transaction.model.TransactionType.DEPOSIT
                then transaction.amount else -transaction.amount end), 0)
            from Transaction transaction
            where transaction.owner.id = :ownerId and (transaction.sender = :wallet or transaction.receiver = :wallet)
                and transaction.status = app.transaction.model.TransactionStatus.SUCCEEDED
                and transaction.createdOn >= :from""")
    BigDecimal sumSettledSince(UUID ownerId, String wallet, LocalDateTime from);

    /** Everything with one person or shop, and whatever does not say who it was with: older transfers. */
    @Query("""
            select transaction from Transaction transaction
            where transaction.owner.id = :ownerId
                and (transaction.counterparty = :name or transaction.counterparty is null)
            order by transaction.createdOn desc""")
    List<Transaction> findAllWith(UUID ownerId, String name);

    /** Declined payments are left out, and those that somebody else has made from a wallet for two. */
    @Query("""
            select transaction from Transaction transaction
            where transaction.owner.id = :ownerId and transaction.card.id is not null
                and transaction.status = app.transaction.model.TransactionStatus.SUCCEEDED
                and transaction.madeBy is null
            order by transaction.createdOn desc""")
    List<Transaction> findLatestByCard(UUID ownerId, Limit limit);

    Optional<Transaction> findByOwnerIdAndRoundUpOf(UUID ownerId, UUID payment);

    /** Declined payments do not count. */
    @Query("""
            select new app.transaction.repository.PaidByCard(transaction.card.id, sum(transaction.amount))
            from Transaction transaction
            where transaction.owner.id = :ownerId and transaction.card.id is not null
                and transaction.status = app.transaction.model.TransactionStatus.SUCCEEDED
                and transaction.createdOn >= :since
            group by transaction.card.id""")
    List<PaidByCard> sumByCard(UUID ownerId, LocalDateTime since);
}
