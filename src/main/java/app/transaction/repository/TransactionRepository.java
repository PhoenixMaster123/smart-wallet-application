package app.transaction.repository;

import app.transaction.model.Transaction;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface TransactionRepository
        extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    List<Transaction> findAllByOwnerId(UUID userId);

    List<Transaction> findByOwnerIdOrderByCreatedOnDesc(UUID userId, Limit limit);

    /** @param wallet the id of one of the owner's wallets, on either side of the movement */
    @Query("""
            select transaction from Transaction transaction
            where transaction.owner.id = :ownerId and (transaction.sender = :wallet or transaction.receiver = :wallet)
            order by transaction.createdOn desc""")
    List<Transaction> findLatestByWallet(UUID ownerId, String wallet, Limit limit);
}
