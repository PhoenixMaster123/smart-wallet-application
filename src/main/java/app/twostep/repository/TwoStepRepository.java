package app.twostep.repository;

import app.twostep.model.TwoStep;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface TwoStepRepository extends JpaRepository<TwoStep, UUID> {

    boolean existsByOwnerId(UUID ownerId);

    Optional<TwoStep> findByOwnerId(UUID ownerId);

    void deleteAllByOwnerId(UUID ownerId);

    /** Locked until the transaction ends, so nobody can use a code twice at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select twoStep from TwoStep twoStep where twoStep.owner.id = :ownerId")
    Optional<TwoStep> lockByOwnerId(UUID ownerId);
}
