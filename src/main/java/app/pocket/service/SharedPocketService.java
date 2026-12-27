package app.pocket.service;

import app.event.InvitationOutcome;
import app.event.PocketInvitationEnded;
import app.event.PocketInvitationSent;
import app.event.PocketMemberLeft;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.pocket.model.MemberStatus;
import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.model.SharedPocket;
import app.pocket.repository.PocketMemberRepository;
import app.pocket.repository.PocketRepository;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ContributionRequest;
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
import java.util.stream.Collectors;

/**
 * Lets others save in somebody's pocket. What they add belongs to its owner, who is the only one to take it out, but
 * they get back what is left of it when the pocket is closed. The pocket is always locked first, so nobody adds
 * anything to one that is being closed.
 */
@Service
public class SharedPocketService {

    private static final int PEOPLE_PER_POCKET = 10;

    private final PocketRepository pocketRepository;
    private final PocketMemberRepository memberRepository;
    private final PocketService pocketService;
    private final UserService userService;
    private final WalletService walletService;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public SharedPocketService(PocketRepository pocketRepository, PocketMemberRepository memberRepository,
                               PocketService pocketService, UserService userService, WalletService walletService,
                               ExchangeRates exchangeRates, ApplicationEventPublisher eventPublisher) {
        this.pocketRepository = pocketRepository;
        this.memberRepository = memberRepository;
        this.pocketService = pocketService;
        this.userService = userService;
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    /** Each of these pockets with those who save in it, by its id. */
    public Map<UUID, SharedPocket> getShared(List<Pocket> pockets) {

        Map<UUID, List<PocketMember>> members = pockets.isEmpty() ? Map.of()
                : memberRepository.findAllIn(pockets.stream().map(Pocket::getId).toList()).stream()
                        .collect(Collectors.groupingBy(member -> member.getPocket().getId()));

        return pockets.stream().collect(Collectors.toMap(Pocket::getId, pocket ->
                new SharedPocket(pocket, members.getOrDefault(pocket.getId(), List.of()))));
    }

    /** What this person can join. */
    public List<PocketMember> getInvitations(UUID personId) {
        return memberRepository.findAllByPersonIdAndStatusOrderByCreatedOn(personId, MemberStatus.INVITED);
    }

    /** The pockets of others that this person saves in. */
    public List<SharedPocket> getJoined(UUID personId) {

        List<Pocket> pockets = memberRepository
                .findAllByPersonIdAndStatusOrderByCreatedOn(personId, MemberStatus.JOINED).stream()
                .map(PocketMember::getPocket).toList();
        Map<UUID, SharedPocket> shared = getShared(pockets);

        return pockets.stream().map(pocket -> shared.get(pocket.getId())).toList();
    }

    /** Where there is still money of this person, also if they have left. */
    public List<PocketMember> getWithMoneyOf(UUID personId) {
        return memberRepository.findWithMoneyOf(personId);
    }

    @Transactional
    public PocketMember invite(User owner, UUID pocketId, String username) {

        Pocket pocket = pocketService.lockOwn(owner, pocketId);
        User person = userService.getOther(owner, username.strip(), "username");
        List<PocketMember> members = memberRepository.findAllIn(List.of(pocketId));
        Optional<PocketMember> known = members.stream()
                .filter(member -> member.getPerson().getId().equals(person.getId())).findFirst();

        known.filter(Predicate.not(PocketMember::isGone)).ifPresent(member -> {
            throw new RejectedException("username", (member.isInvited()
                    ? "%s is already invited." : "%s already saves with you.").formatted(person.getUsername()));
        });
        if (members.stream().filter(Predicate.not(PocketMember::isGone)).count() >= PEOPLE_PER_POCKET - 1) {
            throw new RejectedException("username", "Ten people can save in one pocket at most.");
        }
        if (members.isEmpty()) {
            // Nobody who comes now has to know what was taken out before
            pocket.setTakenOut(null);
            pocketRepository.save(pocket);
        }

        PocketMember member = known.orElseGet(() -> PocketMember.builder()
                .pocket(pocket)
                .person(person)
                .added(BigDecimal.ZERO)
                .remaining(BigDecimal.ZERO)
                .createdOn(LocalDateTime.now())
                .build());
        member.setStatus(MemberStatus.INVITED);
        memberRepository.save(member);
        eventPublisher.publishEvent(new PocketInvitationSent(member.getId()));

        return member;
    }

    @Transactional
    public PocketMember join(User person, UUID pocketId) {

        // Whoever is in it already has pressed the button twice
        PocketMember member = lockMember(pocketId, person).filter(Predicate.not(PocketMember::isGone))
                .orElseThrow(SharedPocketService::noInvitation);

        if (member.isInvited()) {
            member.setStatus(MemberStatus.JOINED);
            eventPublisher.publishEvent(new PocketInvitationEnded(member, InvitationOutcome.JOINED));
        }
        return memberRepository.save(member);
    }

    @Transactional
    public PocketMember decline(User person, UUID pocketId) {

        PocketMember member = lockMember(pocketId, person).filter(PocketMember::isInvited)
                .orElseThrow(SharedPocketService::noInvitation);
        end(member);
        eventPublisher.publishEvent(new PocketInvitationEnded(member, InvitationOutcome.DECLINED));

        return member;
    }

    /** What they have added stays in the pocket. */
    @Transactional
    public PocketMember leave(User person, UUID pocketId) {

        PocketMember member = lockMember(pocketId, person).filter(PocketMember::isJoined)
                .orElseThrow(SharedPocketService::notInIt);
        end(member);
        eventPublisher.publishEvent(new PocketMemberLeft(member));

        return member;
    }

    /**
     * Withdraws an invitation, or gives somebody back what is left of theirs, also if they have left before.
     *
     * @return the member as they were until then
     */
    @Transactional
    public PocketMember remove(User owner, UUID pocketId, UUID memberId) {

        pocketService.lockOwn(owner, pocketId);
        PocketMember member = memberRepository.findByIdAndPocketId(memberId, pocketId)
                .orElseThrow(() -> new NotFoundException("Pocket member by id " + memberId + " not found"));
        PocketMember before = member.toBuilder().build();

        if (member.isInvited()) {
            eventPublisher.publishEvent(new PocketInvitationEnded(member, InvitationOutcome.WITHDRAWN));
        } else {
            pocketService.giveBack(member);
        }
        end(member);

        return before;
    }

    /** Sends money to the owner, who puts it into the pocket at once. So it counts for nobody else. */
    @Transactional
    public Pocket add(User person, UUID pocketId, ContributionRequest form) {

        PocketMember member = lockMember(pocketId, person).filter(PocketMember::isJoined)
                .orElseThrow(SharedPocketService::notInIt);
        Pocket pocket = member.getPocket();
        Wallet into = pocket.getWallet();
        BigDecimal amount = form.getAmount();

        if (!walletService.canReceive(into)) {
            throw new RejectedException("Nothing can be added to %s at the moment.".formatted(pocket.getName()));
        }

        Wallet from = walletService.getOwn(person, form.getWallet());
        if (from.isShared()) {
            // What is left of it goes back to this person, not to both
            throw new RejectedException("wallet", "What you save is yours alone. Choose a wallet of your own.");
        }
        exchangeRates.requireShown(form.getRatesDate(), into.getCurrency(), from.getCurrency(), "wallet");

        walletService.payInto(pocket.getOwner(), into, amount, person, from.getId(),
                "For %s".formatted(pocket.getName()));
        walletService.charge(pocket.getOwner(), into.getId(), amount,
                PocketService.purpose(pocket, "To pocket %s"));
        member.add(amount);
        memberRepository.save(member);

        return pocketService.putIn(pocket, amount);
    }

    /**
     * For somebody who closes their account. What is still theirs in the pockets of others belongs to the owners from
     * then on, because nobody could send it to them any more. Their own pockets are locked together with those: two
     * people who save in the pockets of each other would otherwise wait for one another.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveAllOf(UUID personId) {
        pocketRepository.findIdsAround(personId).forEach(pocketRepository::lockById);
        memberRepository.lockAllByPersonId(personId).forEach(member -> {
            member.setRemaining(BigDecimal.ZERO);
            end(member);
        });
    }

    /** Whoever has added something stays on the list, or it would no longer add up. */
    private void end(PocketMember member) {
        if (member.getAdded().signum() == 0) {
            memberRepository.delete(member);
        } else {
            member.setStatus(MemberStatus.LEFT);
            memberRepository.save(member);
        }
    }

    private Optional<PocketMember> lockMember(UUID pocketId, User person) {
        return pocketRepository.lockById(pocketId)
                .flatMap(pocket -> memberRepository.findByPocketIdAndPersonId(pocketId, person.getId()));
    }

    private static RejectedException noInvitation() {
        return new RejectedException("This invitation is no longer open.");
    }

    private static RejectedException notInIt() {
        return new RejectedException("You are not in this pocket.");
    }
}
