package app.group.service;

import app.event.BillAdded;
import app.exception.NotFoundException;
import app.group.model.BillGroup;
import app.group.model.BillKind;
import app.group.model.BillShare;
import app.group.model.Debts.Debt;
import app.group.model.GroupBill;
import app.group.model.GroupMember;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.model.MemberName;
import app.group.model.PersonSum;
import app.group.repository.BillGroupRepository;
import app.group.repository.BillShareRepository;
import app.group.repository.GroupBillRepository;
import app.group.repository.GroupMemberRepository;
import app.user.model.User;
import app.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The book of every group: who has paid what for whom, and what everybody gets back or owes. Whoever changes something
 * in a group locks it first, so the balances that a change is based on are still right when it is written down.
 */
@Component
public class GroupLedger {

    private static final BigDecimal EVEN = BigDecimal.ZERO.setScale(2);

    private final BillGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupBillRepository billRepository;
    private final BillShareRepository shareRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GroupLedger(BillGroupRepository groupRepository, GroupMemberRepository memberRepository,
                       GroupBillRepository billRepository, BillShareRepository shareRepository,
                       UserRepository userRepository, ApplicationEventPublisher eventPublisher) {
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.billRepository = billRepository;
        this.shareRepository = shareRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    public GroupState getState(UUID groupId) {
        return getState(groupRepository.findById(groupId).orElseThrow(() -> notFound(groupId)));
    }

    /** The same for somebody who is in it. For everybody else there is no such group. */
    public GroupState getOwn(UUID personId, UUID groupId) {
        return requireIn(getState(groupId), personId);
    }

    /** The same for somebody who wants to change something. Until the transaction ends, nobody else can. */
    @Transactional(propagation = Propagation.MANDATORY)
    public GroupState lockOwn(UUID personId, UUID groupId) {
        return requireIn(getState(groupRepository.lockById(groupId).orElseThrow(() -> notFound(groupId))), personId);
    }

    /** The same without asking whose group it is. Empty if everybody has left it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GroupState> lock(UUID groupId) {
        return groupRepository.lockById(groupId).map(this::getState);
    }

    private GroupState getState(BillGroup group) {
        return describe(group, memberRepository.findNamesIn(group.getId()), sumUp(
                billRepository.sumPaidIn(List.of(group.getId())), shareRepository.sumIn(List.of(group.getId())))
                .getOrDefault(group.getId(), Map.of()));
    }

    /**
     * For a transaction that has read something before. It would not see what others have written down since then, so
     * everything is read with a lock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GroupState lockState(UUID groupId) {

        BillGroup group = groupRepository.lockById(groupId).orElseThrow(() -> notFound(groupId));
        List<MemberName> names = memberRepository.lockAllIn(groupId).stream().map(GroupLedger::nameOf).toList();
        List<PersonSum> paid = billRepository.lockAllIn(groupId).stream()
                .map(bill -> new PersonSum(groupId, bill.getPaidBy().getId(), bill.getAmount())).toList();
        List<PersonSum> shares = shareRepository.lockAllIn(groupId).stream()
                .map(share -> new PersonSum(groupId, share.getPerson().getId(), share.getAmount())).toList();

        return describe(group, names, sumUp(paid, shares).getOrDefault(groupId, Map.of()));
    }

    private static MemberName nameOf(GroupMember member) {
        return new MemberName(member.getId(), member.getPerson().getId(), member.getPerson().getUsername(),
                member.isJoined());
    }

    /** What somebody gets back in each of these groups, or owes if it is negative. */
    public Map<UUID, BigDecimal> getBalancesOf(UUID personId, Collection<UUID> groupIds) {

        Map<UUID, Map<UUID, BigDecimal>> balances = groupIds.isEmpty() ? Map.of()
                : sumUp(billRepository.sumPaidIn(groupIds), shareRepository.sumIn(groupIds));

        return groupIds.stream().collect(Collectors.toMap(id -> id,
                id -> balances.getOrDefault(id, Map.of()).getOrDefault(personId, EVEN)));
    }

    /** By group and person: whatever they have paid, without what the bills come to for them. */
    private static Map<UUID, Map<UUID, BigDecimal>> sumUp(List<PersonSum> paid, List<PersonSum> shares) {

        Map<UUID, Map<UUID, BigDecimal>> balances = new HashMap<>();
        Stream.concat(paid.stream(), shares.stream()
                        .map(share -> new PersonSum(share.group(), share.person(), share.amount().negate())))
                .forEach(sum -> balances.computeIfAbsent(sum.group(), group -> new HashMap<>())
                        .merge(sum.person(), sum.amount(), BigDecimal::add));

        return balances;
    }

    private static GroupState describe(BillGroup group, List<MemberName> names, Map<UUID, BigDecimal> balances) {

        Map<Boolean, List<GroupPerson>> people = names.stream().collect(Collectors.partitioningBy(MemberName::joined,
                Collectors.mapping(name -> new GroupPerson(name.member(), name.person(), name.username(),
                        balances.getOrDefault(name.person(), EVEN)), Collectors.toList())));

        return new GroupState(group, people.get(true), people.get(false));
    }

    private static GroupState requireIn(GroupState state, UUID personId) {
        if (!state.hasAll(List.of(personId))) {
            throw notFound(state.group().getId());
        }
        return state;
    }

    private static NotFoundException notFound(UUID groupId) {
        return new NotFoundException("Group by id " + groupId + " not found");
    }

    /** @param shares what it comes to for everybody, by their id. Together they are the amount */
    @Transactional(propagation = Propagation.MANDATORY)
    public GroupBill write(GroupBill bill, Map<UUID, BigDecimal> shares) {

        billRepository.save(bill);
        shareRepository.saveAll(shares.entrySet().stream()
                .map(share -> BillShare.builder()
                        .bill(bill)
                        .person(userRepository.getReferenceById(share.getKey()))
                        .amount(share.getValue())
                        .build())
                .toList());
        eventPublisher.publishEvent(new BillAdded(bill.getId()));

        return bill;
    }

    /**
     * Whoever pays what they owe has paid something that is only for the one who gets it.
     *
     * @param by            who has done that
     * @param transactionId the payment, if there is one
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GroupBill settle(BillGroup group, Debt<GroupPerson> debt, BillKind kind, UUID by, UUID transactionId) {

        LocalDateTime now = LocalDateTime.now();

        return write(GroupBill.builder()
                .group(group)
                .kind(kind)
                .paidBy(load(debt.from().id()))
                .addedBy(load(by))
                .amount(debt.amount())
                .paidOn(now)
                .createdOn(now)
                .transactionId(transactionId)
                .build(), Map.of(debt.to().id(), debt.amount()));
    }

    /** Not only a reference, because a page wants to say who it was when the transaction is over. */
    private User load(UUID personId) {
        return userRepository.findById(personId).orElseThrow();
    }

    /** What was written down by mistake. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void erase(GroupBill bill) {
        shareRepository.deleteAll(shareRepository.findAllByBillId(bill.getId()));
        billRepository.delete(bill);
    }

    /** Everything that was ever written down in a group. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void eraseAll(UUID groupId) {
        shareRepository.deleteAll(shareRepository.lockAllIn(groupId));
        billRepository.deleteAll(billRepository.lockAllIn(groupId));
    }
}
