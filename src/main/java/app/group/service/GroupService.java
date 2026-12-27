package app.group.service;

import app.event.GroupInvitationEnded;
import app.event.GroupInvitationSent;
import app.event.InvitationOutcome;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.group.model.BillGroup;
import app.group.model.BillKind;
import app.group.model.Debts.Debt;
import app.group.model.GroupEntry;
import app.group.model.GroupMember;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.repository.BillGroupRepository;
import app.group.repository.GroupMemberRepository;
import app.user.model.User;
import app.user.service.UserService;
import app.web.dto.GroupRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Groups that share their bills, and who is in them. Nobody can owe anything before they have joined, and nobody can
 * leave before they are even. The last one takes the group with them.
 */
@Service
public class GroupService {

    private static final int PEOPLE_PER_GROUP = 15;

    private final BillGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupLedger ledger;
    private final SettlementService settlementService;
    private final UserService userService;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GroupService(BillGroupRepository groupRepository, GroupMemberRepository memberRepository,
                        GroupLedger ledger, SettlementService settlementService, UserService userService,
                        ExchangeRates exchangeRates, ApplicationEventPublisher eventPublisher) {
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.ledger = ledger;
        this.settlementService = settlementService;
        this.userService = userService;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    /** The groups that somebody has joined, with what they get back or owe there. */
    public List<GroupEntry> getAll(UUID personId) {

        List<GroupEntry> groups = memberRepository.findJoinedBy(personId);
        Map<UUID, BigDecimal> balances =
                ledger.getBalancesOf(personId, groups.stream().map(GroupEntry::id).toList());

        return groups.stream().map(group -> group.with(balances.get(group.id()))).toList();
    }

    /** The groups of this person that a payment is in, as a bill or because it has settled something. */
    public List<BillGroup> getAllWith(UUID personId, UUID transactionId) {
        return memberRepository.findJoinedWith(personId, transactionId);
    }

    /** What this person can join. */
    public List<GroupMember> getInvitations(UUID personId) {
        return memberRepository.findAllByPersonIdAndJoinedOnIsNullOrderByCreatedOn(personId);
    }

    /** Whoever makes a group is in it. The others are invited, all of them or nobody. */
    @Transactional
    public BillGroup create(User user, GroupRequest form) {

        if (!exchangeRates.getCurrencies().contains(form.getCurrency())) {
            throw new RejectedException("currency", "Choose one from the list");
        }

        List<User> others = form.getNames().stream().map(name -> userService.getOther(user, name, "people")).toList();
        if (others.stream().map(User::getId).distinct().count() < others.size()) {
            throw new RejectedException("people", "Enter everybody only once.");
        }
        if (others.size() >= PEOPLE_PER_GROUP) {
            throw groupIsFull("people");
        }

        LocalDateTime now = LocalDateTime.now();
        BillGroup group = groupRepository.save(BillGroup.builder()
                .name(form.getName().strip())
                .currency(form.getCurrency())
                .createdOn(now)
                .build());
        memberRepository.save(GroupMember.builder()
                .group(group)
                .person(user)
                .invitedBy(user)
                .createdOn(now)
                .joinedOn(now)
                .build());
        others.forEach(person -> invite(group, person, user));

        return group;
    }

    @Transactional
    public BillGroup rename(User user, UUID groupId, String name) {

        BillGroup group = ledger.lockOwn(user.getId(), groupId).group();
        group.setName(name.strip());

        return groupRepository.save(group);
    }

    /** Everybody in the group can do that. */
    @Transactional
    public GroupMember invite(User user, UUID groupId, String username) {

        GroupState state = ledger.lockOwn(user.getId(), groupId);
        User person = userService.getOther(user, username.strip(), "username");

        if (isAmong(state.people(), person)) {
            throw new RejectedException("username", "%s is already in the group.".formatted(person.getUsername()));
        }
        if (isAmong(state.invited(), person)) {
            throw new RejectedException("username", "%s is already invited.".formatted(person.getUsername()));
        }
        if (state.people().size() + state.invited().size() >= PEOPLE_PER_GROUP) {
            throw groupIsFull("username");
        }
        return invite(state.group(), person, user);
    }

    private static boolean isAmong(List<GroupPerson> people, User person) {
        return people.stream().anyMatch(known -> known.id().equals(person.getId()));
    }

    private static RejectedException groupIsFull(String field) {
        return new RejectedException(field, "Fifteen people can be in one group at most.");
    }

    private GroupMember invite(BillGroup group, User person, User by) {

        GroupMember member = memberRepository.save(GroupMember.builder()
                .group(group)
                .person(person)
                .invitedBy(by)
                .createdOn(LocalDateTime.now())
                .build());
        eventPublisher.publishEvent(new GroupInvitationSent(member.getId()));

        return member;
    }

    @Transactional
    public BillGroup join(User person, UUID groupId) {

        GroupMember member = lockMember(person, groupId).orElseThrow(GroupService::noInvitation);

        // Whoever is in it already has pressed the button twice
        if (!member.isJoined()) {
            member.setJoinedOn(LocalDateTime.now());
            memberRepository.save(member);
            eventPublisher.publishEvent(new GroupInvitationEnded(member, InvitationOutcome.JOINED));
        }
        return member.getGroup();
    }

    @Transactional
    public BillGroup decline(User person, UUID groupId) {

        GroupMember member = lockMember(person, groupId).filter(Predicate.not(GroupMember::isJoined))
                .orElseThrow(GroupService::noInvitation);
        endInvitation(member, InvitationOutcome.DECLINED);

        return member.getGroup();
    }

    /** Takes an invitation back that is still open. Whoever has joined can only leave by themselves. */
    @Transactional
    public GroupMember withdraw(User user, UUID groupId, UUID memberId) {

        ledger.lockOwn(user.getId(), groupId);
        GroupMember member = memberRepository.findByIdAndGroupId(memberId, groupId)
                .filter(Predicate.not(GroupMember::isJoined))
                .orElseThrow(() -> new NotFoundException("Invitation by id " + memberId + " not found"));
        endInvitation(member, InvitationOutcome.WITHDRAWN);

        return member;
    }

    private void endInvitation(GroupMember member, InvitationOutcome outcome) {
        memberRepository.delete(member);
        eventPublisher.publishEvent(new GroupInvitationEnded(member, outcome));
    }

    private Optional<GroupMember> lockMember(User person, UUID groupId) {
        return groupRepository.lockById(groupId)
                .flatMap(group -> memberRepository.findByGroupIdAndPersonId(groupId, person.getId()));
    }

    private static RejectedException noInvitation() {
        return new RejectedException("This invitation is no longer open.");
    }

    @Transactional
    public BillGroup leave(User person, UUID groupId) {

        GroupState state = ledger.lockOwn(person.getId(), groupId);

        if (!state.of(person.getId()).isEven()) {
            throw new RejectedException("You can leave %s when you are even with the others."
                    .formatted(state.group().getName()));
        }
        settlementService.endRequestsOf(person.getId(), groupId);
        remove(state, person.getId());

        return state.group();
    }

    /**
     * For somebody who closes their account. Nobody can pay them any more and they will not pay either, so what is
     * not settled is written off. It is not a reason to stay: others could keep somebody here with a bill that is
     * not true.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveAllOf(UUID personId) {
        for (UUID groupId : memberRepository.findGroupIdsOf(personId)) {
            GroupState state = ledger.lockState(groupId);

            for (Debt<GroupPerson> debt : state.getDebts()) {
                if (debt.from().id().equals(personId) || debt.to().id().equals(personId)) {
                    ledger.settle(state.group(), debt, BillKind.WRITTEN_OFF, personId, null);
                }
            }
            remove(state, personId);
        }
    }

    /** What they have paid and what was paid for them stays there with their name. */
    private void remove(GroupState state, UUID personId) {

        UUID groupId = state.group().getId();
        boolean lastOne = state.people().stream().allMatch(person -> person.id().equals(personId));

        for (GroupMember member : memberRepository.lockAllIn(groupId)) {
            if (member.getPerson().getId().equals(personId)) {
                memberRepository.delete(member);
            } else if (lastOne) {
                endInvitation(member, InvitationOutcome.WITHDRAWN);
            }
        }
        if (lastOne) {
            settlementService.forgetRequestsIn(groupId);
            ledger.eraseAll(groupId);
            groupRepository.delete(state.group());
        }
    }
}
