package app.exchange.repository;

import app.exchange.model.RateAlert;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RateAlertRepository extends JpaRepository<RateAlert, UUID> {

    List<RateAlert> findAllByOwnerIdOrderByCreatedOnDesc(UUID ownerId);

    Optional<RateAlert> findByIdAndOwnerId(UUID id, UUID ownerId);

    void deleteAllByOwnerId(UUID ownerId);

    /** Whoever comes second waits, and then finds that it is gone. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RateAlert> findWithLockById(UUID id);
}
