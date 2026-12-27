package app.pocket.service;

import app.event.SharedMoneyUsed;
import app.event.TargetReached;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.model.SharedPocket;
import app.pocket.repository.PocketMemberRepository;
import app.pocket.repository.PocketRepository;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import app.utils.ComingDays;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Moves money between a wallet and the pockets that belong to it. The pocket is
 * locked first and its wallet second, always, so two moves never block each other
 * and what is in both together never changes. What others have added to a pocket
 * goes back to them, see {@link SharedPocketService}.
 */
@Service
public class PocketService {

    private final PocketRepository pocketRepository;
    private final PocketMemberRepository memberRepository;
    private final WalletService walletService;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public PocketService(PocketRepository pocketRepository, PocketMemberRepository memberRepository,
                         WalletService walletService, ExchangeRates exchangeRates,
                         ApplicationEventPublisher eventPublisher) {
        this.pocketRepository = pocketRepository;
        this.memberRepository = memberRepository;
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    /** In the order they were created. */
    public List<Pocket> getAll(UUID ownerId) {
        return pocketRepository.findAllByOwnerIdOrderByCreatedOn(ownerId);
    }

    /** What these pockets hold together, in euros. */
    public BigDecimal totalInEuro(List<Pocket> pockets) {
        return pockets.stream()
                .map(pocket -> exchangeRates.inEuro(pocket.getBalance(), pocket.getWallet().getCurrency()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Transactional
    public Pocket create(User user, PocketRequest request) {

        if (request.getWallet() == null) {
            throw new RejectedException("wallet", "Choose a wallet");
        }

        Wallet wallet = walletService.lockOwn(user, request.getWallet());
        if (wallet.isShared()) {
            throw new RejectedException("wallet", "A pocket belongs to one person. Choose a wallet of your own.");
        }
        walletService.requireActive(wallet, "wallet");
        requireFuture(request.getTargetDate());

        return pocketRepository.save(Pocket.builder()
                .owner(user)
                .wallet(wallet)
                .name(request.getName().strip())
                .balance(BigDecimal.ZERO.setScale(2))
                .targetAmount(request.getTargetAmount())
                .targetDate(request.getTargetDate())
                .createdOn(LocalDateTime.now())
                .build());
    }

    /** Changes the name and the target. */
    @Transactional
    public Pocket edit(User user, UUID pocketId, PocketRequest request) {

        Pocket pocket = lockOwn(user, pocketId);

        // The date it already has may have passed since
        if (request.getTargetDate() != null && !request.getTargetDate().equals(pocket.getTargetDate())) {
            requireFuture(request.getTargetDate());
        }

        pocket.setName(request.getName().strip());
        pocket.setTargetAmount(request.getTargetAmount());
        pocket.setTargetDate(request.getTargetDate());

        return save(pocket);
    }

    @Transactional
    public Pocket moveIn(User user, UUID pocketId, BigDecimal amount) {

        Pocket pocket = lockOwn(user, pocketId);
        Wallet wallet = lockWalletOf(pocket);

        if (!walletService.hasSufficientFunds(wallet, amount)) {
            throw new RejectedException("amount", "There is not that much in %s".formatted(wallet.getNickname()));
        }

        walletService.charge(user, wallet.getId(), amount, purpose(pocket, "To pocket %s"));

        return putIn(pocket, amount);
    }

    /** Adds what has just left the wallet. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Pocket putIn(Pocket pocket, BigDecimal amount) {
        pocket.setBalance(pocket.getBalance().add(amount));

        return save(pocket);
    }

    /** However a pocket has come to its target, nothing more goes in by itself then. */
    private Pocket save(Pocket pocket) {
        if (pocket.getSaving() != null && pocket.isReached()) {
            pocket.setSaving(null);
            eventPublisher.publishEvent(new TargetReached(pocket.getId()));
        }
        return pocketRepository.save(pocket);
    }

    @Transactional
    public Pocket takeOut(User user, UUID pocketId, BigDecimal amount) {

        Pocket pocket = lockOwn(user, pocketId);

        if (pocket.getBalance().compareTo(amount) < 0) {
            throw new RejectedException("amount", "There is not that much in %s".formatted(pocket.getName()));
        }

        returnMoney(pocket, amount);
        List<PocketMember> used = withMembers(pocket).takeOut(amount);
        memberRepository.saveAll(used);
        used.forEach(member -> eventPublisher.publishEvent(new SharedMoneyUsed(member, amount)));

        return pocketRepository.save(pocket);
    }

    /** Lets card payments from its wallet be rounded up into this pocket instead of any other, or ends that. */
    @Transactional
    public Pocket setRoundUps(User user, UUID pocketId, boolean on) {

        Pocket pocket = lockOwn(user, pocketId);
        Wallet wallet = walletService.lockOwn(user, pocket.getWallet().getId());

        if (on) {
            wallet.setRoundUpsInto(pocketId);
        } else {
            stopCollecting(pocket, wallet);
        }
        return pocket;
    }

    /** Lets the change go into the pocket several times, or once again. */
    @Transactional
    public Pocket setRoundUpTimes(User user, UUID pocketId, int times) {

        Pocket pocket = lockOwn(user, pocketId);

        if (!Pocket.ROUND_UP_TIMES.contains(times)) {
            throw new RejectedException("Choose 1, 2, 3, 5 or 10 times the change.");
        }
        pocket.setRoundUpTimes(times);

        return pocketRepository.save(pocket);
    }

    /** The pocket that gets the change of card payments from this wallet, if there is one. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Pocket> lockForRoundUps(Wallet wallet) {
        return Optional.ofNullable(wallet.getRoundUpsInto())
                .flatMap(pocketId -> pocketRepository.lockByIdAndOwnerId(pocketId, wallet.getOwner().getId()));
    }

    /**
     * Moves what the price was short of the next whole amount into the pocket, as many times as its owner wants.
     * If that much is not left in the wallet, nothing moves: the payment is what matters.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void roundUp(Transaction payment, Pocket pocket) {

        BigDecimal change = pocket.getRoundUpOf(payment.getAmount());

        if (change.signum() == 0 || payment.getBalanceLeft().compareTo(change) < 0) {
            return;
        }

        walletService.charge(pocket.getOwner(), pocket.getWallet().getId(), change, Purpose.builder()
                .description("Round-up to pocket %s".formatted(pocket.getName()))
                .category(TransactionCategory.ROUND_UP)
                .counterparty(pocket.getName())
                .roundUpOf(payment.getId())
                .build());
        pocket.collect(change);
        save(pocket);
    }

    /**
     * Removes the pocket. What is in it goes back to its wallet, and from there to those who have added it.
     *
     * @return the pocket as it was, so it tells how much that is
     */
    @Transactional
    public SharedPocket close(User user, UUID pocketId) {

        Pocket pocket = lockOwn(user, pocketId);
        SharedPocket shared = withMembers(pocket);

        returnMoney(pocket, pocket.getBalance(), shared.getOwed());
        stopCollecting(pocket, walletService.lockOwn(user, pocket.getWallet().getId()));
        memberRepository.deleteAll(shared.members());
        pocketRepository.delete(pocket);

        return shared;
    }

    /** Sends somebody who saves in the pocket as well what is left of theirs. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void giveBack(PocketMember member) {

        Pocket pocket = member.getPocket();
        BigDecimal amount = member.getRemaining();

        if (member.hasMoney()) {
            returnMoney(pocket, amount, List.of(member));
            pocket.setBalance(pocket.getBalance().subtract(amount));
            pocketRepository.save(pocket);
            member.takeBack();
        }
    }

    /**
     * Deletes the pockets of somebody who leaves.
     *
     * @return those that are still there, because there is money in them
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Pocket> closeAllOf(UUID ownerId) {

        List<Pocket> pockets = pocketRepository.lockAllByOwnerId(ownerId);
        List<Pocket> empty = pockets.stream().filter(Predicate.not(Pocket::hasMoney)).toList();
        memberRepository.deleteAll(memberRepository.lockAllIn(empty.stream().map(Pocket::getId).toList()));
        pocketRepository.deleteAll(empty);

        return pockets.stream().filter(Pocket::hasMoney).toList();
    }

    private static void stopCollecting(Pocket pocket, Wallet wallet) {
        if (pocket.getId().equals(wallet.getRoundUpsInto())) {
            wallet.setRoundUpsInto(null);
        }
    }

    private void returnMoney(Pocket pocket, BigDecimal amount) {
        Wallet wallet = lockWalletOf(pocket);
        walletService.credit(pocket.getOwner(), wallet.getId(), amount, purpose(pocket, "From pocket %s"));
    }

    /**
     * It is not sent from the pocket itself, so that the wallet and its statement explain where it has gone.
     *
     * @param amount what leaves the pocket
     * @param owed   those who get their part of that
     */
    private void returnMoney(Pocket pocket, BigDecimal amount, List<PocketMember> owed) {

        List<User> people = owed.stream().map(PocketMember::getPerson).toList();
        walletService.lockToPay(pocket.getWallet(), people).stream().findFirst().ifPresent(person -> {
            throw cannotGetItBack(person);
        });

        if (amount.signum() > 0) {
            returnMoney(pocket, amount);
        }
        owed.forEach(this::sendBack);
    }

    private void sendBack(PocketMember member) {

        Pocket pocket = member.getPocket();
        User person = member.getPerson();
        Transaction payment;

        try {
            payment = walletService.transfer(pocket.getOwner(), TransferRequest.builder()
                    .walletId(pocket.getWallet().getId())
                    .recipientUsername(person.getUsername())
                    .amount(member.getRemaining())
                    .note("From %s".formatted(pocket.getName()))
                    .build());
        } catch (RejectedException e) {
            // Less than a cent in the currency of their wallet
            throw cannotGetItBack(person);
        }

        if (payment.getStatus() != TransactionStatus.SUCCEEDED) {
            throw new IllegalStateException("The money of %s could not be sent: %s".formatted(
                    person.getId(), payment.getFailureReason()));
        }
    }

    private static RejectedException cannotGetItBack(User person) {
        return new RejectedException(("%s cannot get their money back at the moment, so nothing has changed. "
                + "Try it again later, or take it out and settle it with them.").formatted(person.getUsername()));
    }

    /** With the pocket locked, nobody can join, leave or add anything. */
    private SharedPocket withMembers(Pocket pocket) {
        return new SharedPocket(pocket, memberRepository.findAllIn(List.of(pocket.getId())));
    }

    /** The pocket, locked until the transaction ends. One of somebody else is not found. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Pocket lockOwn(User user, UUID pocketId) {
        return pocketRepository.lockByIdAndOwnerId(pocketId, user.getId())
                .orElseThrow(() -> new NotFoundException("Pocket by id " + pocketId + " not found"));
    }

    private Wallet lockWalletOf(Pocket pocket) {
        Wallet wallet = walletService.lockOwn(pocket.getOwner(), pocket.getWallet().getId());
        walletService.requireActive(wallet, "amount");

        return wallet;
    }

    static Purpose purpose(Pocket pocket, String description) {
        return Purpose.builder()
                .description(description.formatted(pocket.getName()))
                .category(TransactionCategory.POCKET)
                .counterparty(pocket.getName())
                .build();
    }

    private static void requireFuture(LocalDate date) {
        if (date == null) {
            return;
        }
        if (!date.isAfter(LocalDate.now())) {
            throw new RejectedException("targetDate", "Choose a day in the future");
        }
        ComingDays.requireInReach(date, "targetDate");
    }
}
