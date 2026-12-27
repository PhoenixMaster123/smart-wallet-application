package app.pocket.repository;

import app.pocket.model.Pocket;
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
public interface PocketRepository extends JpaRepository<Pocket, UUID> {

    List<Pocket> findAllByOwnerIdOrderByCreatedOn(UUID ownerId);

    /** Every pocket of one person, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select pocket from Pocket pocket where pocket.owner.id = :ownerId order by pocket.id")
    List<Pocket> lockAllByOwnerId(UUID ownerId);

    /** The pockets of one person and those that they save in with somebody else. */
    @Query("select pocket.id from Pocket pocket where pocket.owner.id = :personId or pocket.id in"
            + " (select member.pocket.id from PocketMember member where member.person.id = :personId)"
            + " order by pocket.id")
    List<UUID> findIdsAround(UUID personId);

    @Query("select pocket.id from Pocket pocket where pocket.saving.nextDate <= :today"
            + " order by pocket.saving.nextDate, pocket.createdOn")
    List<UUID> findDue(LocalDate today);

    /** The pocket, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select pocket from Pocket pocket where pocket.id = :id")
    Optional<Pocket> lockById(UUID id);

    /** The same for its owner. Empty for everybody else. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select pocket from Pocket pocket where pocket.id = :id and pocket.owner.id = :ownerId")
    Optional<Pocket> lockByIdAndOwnerId(UUID id, UUID ownerId);
}
