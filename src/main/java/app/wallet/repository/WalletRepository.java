package app.wallet.repository;

import app.wallet.model.Wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WalletRepository extends JpaRepository<Wallet, UUID> {
    List<Wallet> findByOwnerUsername(String recipientUsername);

    int countByOwnerId(UUID ownerId);

    /** Every wallet of one user, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select wallet from Wallet wallet where wallet.owner.id = :ownerId order by wallet.id")
    List<Wallet> lockAllByOwnerId(UUID ownerId);
}
