package app.request.repository;

import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.model.RequestEntry;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRequestRepository extends JpaRepository<PaymentRequest, UUID> {

    /** The requests of one person as they see them, without loading everybody they are from or for. */
    String ENTRIES = """
            select new app.request.model.RequestEntry(request.id,
                case when payer.id = :userId then true else false end,
                case when payer.id = :userId then requester.username else payer.username end,
                request.amount, wallet.currency, request.note, request.status,
                request.createdOn, request.answeredOn, wallet.id)
            from PaymentRequest request
            join request.requester requester join request.payer payer join request.wallet wallet
            where (requester.id = :userId or payer.id = :userId)
            """;

    /** Those that wait for an answer, the latest first. */
    @Query(ENTRIES + " and request.status = app.request.model.PaymentRequestStatus.OPEN"
            + " order by request.createdOn desc")
    List<RequestEntry> findOpen(UUID userId);

    @Query(ENTRIES + " and request.status <> app.request.model.PaymentRequestStatus.OPEN"
            + " order by request.answeredOn desc")
    List<RequestEntry> findAnswered(UUID userId, Limit limit);

    int countByPayerIdAndStatus(UUID payerId, PaymentRequestStatus status);

    /** What this person asks others to pay into that wallet, as long as nobody has answered. */
    @Query("select request.id from PaymentRequest request"
            + " where request.wallet.id = :walletId and request.requester.id = :requesterId"
            + " and request.status = app.request.model.PaymentRequestStatus.OPEN order by request.id")
    List<UUID> findOpenInto(UUID walletId, UUID requesterId);

    /** Those from or for one person that wait for an answer, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from PaymentRequest request"
            + " where (request.requester.id = :userId or request.payer.id = :userId)"
            + " and request.status = app.request.model.PaymentRequestStatus.OPEN order by request.id")
    List<PaymentRequest> lockOpen(UUID userId);

    /** The request, locked until the transaction ends, whoever it is from or for. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from PaymentRequest request where request.id = :id")
    Optional<PaymentRequest> lockById(UUID id);

    /** The request, locked until the transaction ends. Empty for everybody who is not the one asked. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from PaymentRequest request where request.id = :id and request.payer.id = :payerId")
    Optional<PaymentRequest> lockByIdAndPayerId(UUID id, UUID payerId);

    /** The same for the one who asked. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from PaymentRequest request where request.id = :id and request.requester.id = :requesterId")
    Optional<PaymentRequest> lockByIdAndRequesterId(UUID id, UUID requesterId);
}
