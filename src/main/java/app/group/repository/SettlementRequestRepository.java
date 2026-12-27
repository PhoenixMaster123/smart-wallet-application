package app.group.repository;

import app.group.model.AskedDebt;
import app.group.model.SettlementRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SettlementRequestRepository extends JpaRepository<SettlementRequest, UUID> {

    /** Those that wait for an answer. */
    @Query("select new app.group.model.AskedDebt(request.id, request.payer.id, request.requester.id,"
            + " settlement.amount, request.createdOn)"
            + " from SettlementRequest settlement join settlement.request request"
            + " where settlement.group.id = :groupId"
            + " and request.status = app.request.model.PaymentRequestStatus.OPEN")
    List<AskedDebt> findOpenIn(UUID groupId);

    /** The group in which a request settles something, if there is one. That never changes. */
    @Query("select settlement.group.id from SettlementRequest settlement where settlement.request.id = :requestId")
    Optional<UUID> findGroupIdOf(UUID requestId);

    Optional<SettlementRequest> findByRequestId(UUID requestId);

    /** As they are now, also in a transaction that has read something before. The group is locked already. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select settlement from SettlementRequest settlement where settlement.group.id = :groupId")
    List<SettlementRequest> lockAllIn(UUID groupId);
}
