package app.group.repository;

import app.group.model.BillGroup;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface BillGroupRepository extends JpaRepository<BillGroup, UUID> {

    /** The group, locked until the transaction ends. Everything in it changes only with this lock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select billGroup from BillGroup billGroup where billGroup.id = :id")
    Optional<BillGroup> lockById(UUID id);
}
