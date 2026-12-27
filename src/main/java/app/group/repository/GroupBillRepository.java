package app.group.repository;

import app.group.model.BillEntry;
import app.group.model.GroupBill;
import app.group.model.PersonSum;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupBillRepository extends JpaRepository<GroupBill, UUID> {

    /** What everybody has paid in these groups. */
    @Query("select new app.group.model.PersonSum(bill.group.id, bill.paidBy.id, sum(bill.amount))"
            + " from GroupBill bill where bill.group.id in :groupIds group by bill.group.id, bill.paidBy.id")
    List<PersonSum> sumPaidIn(Collection<UUID> groupIds);

    /** The latest first. */
    @Query(value = "select new app.group.model.BillEntry(bill.id, bill.kind, payer.id, payer.username, adder.id,"
            + " adder.username, bill.description, bill.amount, bill.paidOn, bill.transactionId)"
            + " from GroupBill bill join bill.paidBy payer join bill.addedBy adder where bill.group.id = :groupId"
            + " order by bill.paidOn desc, bill.createdOn desc, bill.id",
            countQuery = "select count(bill) from GroupBill bill where bill.group.id = :groupId")
    Page<BillEntry> findLatest(UUID groupId, Pageable page);

    Optional<GroupBill> findByIdAndGroupId(UUID id, UUID groupId);

    boolean existsByGroupIdAndTransactionId(UUID groupId, UUID transactionId);

    /** Those of these payments that are in the group already. */
    @Query("select bill.transactionId from GroupBill bill"
            + " where bill.group.id = :groupId and bill.transactionId in :transactionIds")
    List<UUID> findPaymentsIn(UUID groupId, Collection<UUID> transactionIds);

    /** As they are now, also in a transaction that has read something before. The group is locked already. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select bill from GroupBill bill where bill.group.id = :groupId")
    List<GroupBill> lockAllIn(UUID groupId);
}
