package app.group.repository;

import app.group.model.BillGroup;
import app.group.model.GroupEntry;
import app.group.model.GroupMember;
import app.group.model.MemberName;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {

    /** Everybody in the order in which they have joined, and everybody who is invited. */
    @Query("select new app.group.model.MemberName(member.id, person.id, person.username,"
            + " case when member.joinedOn is null then false else true end)"
            + " from GroupMember member join member.person person where member.group.id = :groupId"
            + " order by member.joinedOn, member.createdOn, person.username")
    List<MemberName> findNamesIn(UUID groupId);

    /** The groups that somebody has joined, the newest first. What they owe there is still missing. */
    @Query("select new app.group.model.GroupEntry(billGroup.id, billGroup.name, billGroup.currency,"
            + " (select count(other) from GroupMember other"
            + " where other.group = billGroup and other.joinedOn is not null), 0bd)"
            + " from GroupMember member join member.group billGroup"
            + " where member.person.id = :personId and member.joinedOn is not null"
            + " order by billGroup.createdOn desc, billGroup.id")
    List<GroupEntry> findJoinedBy(UUID personId);

    /** Those of them that a payment is in, as a bill or because it has settled something. */
    @Query("select billGroup from GroupMember member join member.group billGroup"
            + " where member.person.id = :personId and member.joinedOn is not null and exists"
            + " (select 1 from GroupBill bill where bill.group = billGroup and bill.transactionId = :transactionId)"
            + " order by billGroup.createdOn desc, billGroup.id")
    List<BillGroup> findJoinedWith(UUID personId, UUID transactionId);

    List<GroupMember> findAllByPersonIdAndJoinedOnIsNullOrderByCreatedOn(UUID personId);

    Optional<GroupMember> findByGroupIdAndPersonId(UUID groupId, UUID personId);

    Optional<GroupMember> findByIdAndGroupId(UUID id, UUID groupId);

    /** Every group that somebody is in or invited to. */
    @Query("select member.group.id from GroupMember member where member.person.id = :personId order by member.group.id")
    List<UUID> findGroupIdsOf(UUID personId);

    /** As they are now, also in a transaction that has read something before. The group is locked already. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from GroupMember member join member.person person where member.group.id = :groupId"
            + " order by member.joinedOn, member.createdOn, person.username")
    List<GroupMember> lockAllIn(UUID groupId);
}
