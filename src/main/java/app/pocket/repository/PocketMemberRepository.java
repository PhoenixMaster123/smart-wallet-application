package app.pocket.repository;

import app.pocket.model.MemberStatus;
import app.pocket.model.PocketMember;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Whoever changes something here has locked the pocket before, so there are hardly any locks of its own. */
@Repository
public interface PocketMemberRepository extends JpaRepository<PocketMember, UUID> {

    /** In the order they were invited. */
    @Query("select member from PocketMember member where member.pocket.id in :pocketIds"
            + " order by member.createdOn, member.id")
    List<PocketMember> findAllIn(Collection<UUID> pocketIds);

    Optional<PocketMember> findByPocketIdAndPersonId(UUID pocketId, UUID personId);

    Optional<PocketMember> findByIdAndPocketId(UUID id, UUID pocketId);

    List<PocketMember> findAllByPersonIdAndStatusOrderByCreatedOn(UUID personId, MemberStatus status);

    /** Where there is still money of theirs. */
    @Query("select member from PocketMember member where member.person.id = :personId and member.remaining > 0"
            + " order by member.createdOn")
    List<PocketMember> findWithMoneyOf(UUID personId);

    /** As they are now, also in a transaction that has read something before. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from PocketMember member where member.person.id = :personId")
    List<PocketMember> lockAllByPersonId(UUID personId);

    /** The same for those who save in these pockets. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from PocketMember member where member.pocket.id in :pocketIds")
    List<PocketMember> lockAllIn(Collection<UUID> pocketIds);
}
