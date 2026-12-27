package app.group.repository;

import app.group.model.BillShare;
import app.group.model.PersonSum;
import app.group.model.ShareEntry;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface BillShareRepository extends JpaRepository<BillShare, UUID> {

    /** What the bills of these groups come to for everybody. */
    @Query("select new app.group.model.PersonSum(bill.group.id, share.person.id, sum(share.amount))"
            + " from BillShare share join share.bill bill where bill.group.id in :groupIds"
            + " group by bill.group.id, share.person.id")
    List<PersonSum> sumIn(Collection<UUID> groupIds);

    @Query("select new app.group.model.ShareEntry(share.bill.id, person.id, person.username, share.amount)"
            + " from BillShare share join share.person person where share.bill.id in :billIds"
            + " order by person.username")
    List<ShareEntry> findEntriesOf(Collection<UUID> billIds);

    List<BillShare> findAllByBillId(UUID billId);

    /** As they are now, also in a transaction that has read something before. The group is locked already. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select share from BillShare share join share.bill bill where bill.group.id = :groupId")
    List<BillShare> lockAllIn(UUID groupId);
}
