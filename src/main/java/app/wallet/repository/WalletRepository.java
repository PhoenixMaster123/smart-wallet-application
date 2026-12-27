package app.wallet.repository;

import app.wallet.model.Wallet;
import app.wallet.model.WalletInvitation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    /** Those that nobody else can use. What is sent to somebody by name never arrives where another can take it. */
    @Query("select wallet from Wallet wallet"
            + " where wallet.owner.username = :recipientUsername and wallet.sharedOn is null")
    List<Wallet> findByOwnerUsername(String recipientUsername);

    /** Their plan limits how many somebody has of their own. */
    @Query("select count(wallet) from Wallet wallet where wallet.owner.id = :ownerId and wallet.sharedOn is null")
    int countByOwnerId(UUID ownerId);

    /** The wallet that this person shares with somebody, or that is meant for that. */
    @Query("select wallet from Wallet wallet"
            + " where wallet.sharedOn is not null and (wallet.owner.id = :personId or wallet.partner.id = :personId)")
    Optional<Wallet> findSharedOf(UUID personId);

    /** Those that this person is invited to. */
    @Query("select wallet from Wallet wallet where wallet.invited.id = :personId")
    List<Wallet> findAllInviting(UUID personId);

    /** The same as this person sees it. */
    @Query("select new app.wallet.model.WalletInvitation("
            + "wallet.id, wallet.nickname, wallet.currency, owner.username)"
            + " from Wallet wallet join wallet.owner owner"
            + " where wallet.invited.id = :personId order by wallet.updatedOn desc")
    List<WalletInvitation> findInvitations(UUID personId);

    /** The name of the one who is invited to that wallet. */
    @Query("select person.username from Wallet wallet join wallet.invited person where wallet.id = :walletId")
    Optional<String> findInvited(UUID walletId);

    /** Every wallet of one user, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select wallet from Wallet wallet where wallet.owner.id = :ownerId order by wallet.id")
    List<Wallet> lockAllByOwnerId(UUID ownerId);
}
