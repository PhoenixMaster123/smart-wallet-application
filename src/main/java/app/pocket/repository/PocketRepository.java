package app.pocket.repository;

import app.pocket.model.Pocket;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PocketRepository extends JpaRepository<Pocket, UUID> {

    List<Pocket> findAllByOwnerIdOrderByCreatedOn(UUID ownerId);

    /** The pocket, locked until the transaction ends. Empty for one of somebody else, too. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select pocket from Pocket pocket where pocket.id = :id and pocket.owner.id = :ownerId")
    Optional<Pocket> lockByIdAndOwnerId(UUID id, UUID ownerId);
}
