package app.wallet.service;

import app.card.service.CardService;
import app.event.InvitationOutcome;
import app.event.SharedWalletLeft;
import app.event.WalletInvitationEnded;
import app.event.WalletInvitationSent;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeOrderService;
import app.request.service.PaymentRequestService;
import app.schedule.service.ScheduledTransferService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.model.WalletInvitation;
import app.wallet.model.WalletStatus;
import app.wallet.repository.WalletRepository;
import app.web.dto.SharedWalletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Wallets for two people. Both can use all of the money, and everybody is in one of them at most. */
@Service
public class SharedWalletService {

    private final WalletRepository walletRepository;
    private final WalletService walletService;
    private final UserService userService;
    private final CardService cardService;
    private final ScheduledTransferService scheduleService;
    private final ExchangeOrderService orderService;
    private final PaymentRequestService requestService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public SharedWalletService(WalletRepository walletRepository, WalletService walletService, UserService userService,
                               CardService cardService, ScheduledTransferService scheduleService,
                               ExchangeOrderService orderService, PaymentRequestService requestService,
                               ApplicationEventPublisher eventPublisher) {
        this.walletRepository = walletRepository;
        this.walletService = walletService;
        this.userService = userService;
        this.cardService = cardService;
        this.scheduleService = scheduleService;
        this.orderService = orderService;
        this.requestService = requestService;
        this.eventPublisher = eventPublisher;
    }

    /** Which wallets this person could join, the latest first. */
    public List<WalletInvitation> getInvitations(UUID personId) {
        return walletRepository.findInvitations(personId);
    }

    /** Who is invited to that wallet and has not answered yet. */
    public Optional<String> getInvited(UUID walletId) {
        return walletRepository.findInvited(walletId);
    }

    /** Opens an empty wallet and invites somebody. It can be used before they have answered. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Wallet open(User user, SharedWalletRequest form) {

        // Looked up after that, so a form that is sent twice at once does not open two
        walletService.lockAllOf(user);
        requireNoOther(user, "You already have a wallet for two: %s. Close it before you open another one.",
                "You already have a wallet for two: %s. Leave it before you open another one.");

        User person = userService.getOther(user, form.getUsername().strip(), "username");
        Wallet wallet = walletService.create(user, form.getNickname().strip(), form.getCurrency());
        wallet.setSharedOn(wallet.getCreatedOn());

        return invite(wallet, person);
    }

    @Transactional
    public Wallet invite(User user, UUID walletId, String username) {

        Wallet wallet = lockShared(user, walletId);
        User person = userService.getOther(user, username.strip(), "username");

        wallet.getOther(user.getId()).ifPresent(other -> {
            throw new RejectedException("username", "Only two people can share a wallet, and %s is in it.",
                    other.getUsername());
        });
        if (wallet.getInvited() != null) {
            throw new RejectedException("username", "%s is invited already. Take that back first.",
                    wallet.getInvited().getUsername());
        }
        return invite(wallet, person);
    }

    private Wallet invite(Wallet wallet, User person) {

        wallet.setInvited(person);
        Wallet saved = save(wallet);
        eventPublisher.publishEvent(new WalletInvitationSent(saved.getId()));

        return saved;
    }

    /** @return who was invited until then */
    @Transactional
    public User withdraw(User user, UUID walletId) {

        Wallet wallet = lockShared(user, walletId);

        wallet.getOther(user.getId()).ifPresent(other -> {
            throw new RejectedException(null, "%s is in it already.", other.getUsername());
        });
        if (wallet.getInvited() == null) {
            throw new RejectedException("Nobody is invited.");
        }
        return endInvitation(wallet, InvitationOutcome.WITHDRAWN);
    }

    /** What others have done until the wallets are locked counts, so nothing may be read as it was before that. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Wallet join(User person, UUID walletId) {

        Wallet wallet = lockWithOwn(person, walletId).orElseThrow(SharedWalletService::noInvitation);

        if (wallet.isShared() && wallet.isUsedBy(person.getId())) {
            // The button was pressed twice
            return wallet;
        }
        requireInvited(wallet, person);
        requireNoOther(person, "You already have a wallet for two: %s. Close it before you join another one.",
                "You already have a wallet for two: %s. Leave it before you join another one.");

        wallet.setPartner(person);
        wallet.setPartnerSince(LocalDateTime.now());
        endInvitation(wallet, InvitationOutcome.JOINED);

        return wallet;
    }

    @Transactional
    public Wallet decline(User person, UUID walletId) {

        Wallet wallet = walletRepository.findById(walletId).orElseThrow(SharedWalletService::noInvitation);
        walletService.lockAll(List.of(wallet));
        requireInvited(wallet, person);
        endInvitation(wallet, InvitationOutcome.DECLINED);

        return wallet;
    }

    /**
     * The money stays with the other one. Whoever is alone in it has to take it out first, and closes it.
     *
     * @param shown how much the page said that they leave behind
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Wallet leave(User person, UUID walletId, BigDecimal shown) {

        endWhatUsesIt(person, walletId);
        Wallet wallet = lockWithOwn(person, walletId)
                .filter(found -> found.isShared() && found.isUsedBy(person.getId()))
                .orElseThrow(() -> notFound(walletId));
        // They may have started something new until then. From now on they cannot.
        endWhatUsesIt(person, walletId);

        if (shown == null || shown.compareTo(wallet.getBalance()) != 0) {
            throw new RejectedException(null, "The balance of %s has changed. Look at it again before you leave.",
                    wallet.getNickname());
        }
        if (wallet.hasMoney() && wallet.getOther(person.getId()).isEmpty()) {
            throw new RejectedException(null, "There is still money in %s. Move it to another wallet first.",
                    wallet.getNickname());
        }
        return leave(wallet, person);
    }

    /** In the order in which a payment takes them: the wallet itself comes last. */
    private void endWhatUsesIt(User person, UUID walletId) {
        cardService.deleteAllFor(person.getId(), walletId);
        scheduleService.removeAllFrom(person.getId(), walletId);
        orderService.cancelAllWith(person.getId(), walletId);
        requestService.cancelAllInto(person.getId(), walletId);
    }

    private Wallet leave(Wallet wallet, User person) {

        Optional<User> other = wallet.getOther(person.getId());

        if (other.isPresent()) {
            boolean opened = wallet.getOwner().getId().equals(person.getId());
            wallet.setOwner(other.get());
            wallet.setOwnerSince(opened ? wallet.getPartnerSince() : wallet.getOwnerSince());
            wallet.setPartner(null);
            wallet.setPartnerSince(null);
            eventPublisher.publishEvent(new SharedWalletLeft(wallet, person));
        } else {
            if (wallet.getInvited() != null) {
                endInvitation(wallet, InvitationOutcome.WITHDRAWN);
            }
            // What was paid into it stays in the history of others, so it is not deleted
            wallet.setOwner(null);
            wallet.setStatus(WalletStatus.INACTIVE);
        }
        return save(wallet);
    }

    /** For somebody who closes their account. A wallet with money that nobody else is in stays as it is. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveAllOf(User person) {

        Optional<Wallet> used = walletRepository.findSharedOf(person.getId());
        List<Wallet> inviting = walletRepository.findAllInviting(person.getId());
        walletService.lockAll(Stream.of(used.stream(), inviting.stream(), ownOf(person))
                .flatMap(wallets -> wallets).toList());

        inviting.stream().filter(wallet -> isInvited(wallet, person))
                .forEach(wallet -> endInvitation(wallet, InvitationOutcome.DECLINED));
        used.filter(wallet -> wallet.isUsedBy(person.getId()))
                .filter(wallet -> !wallet.hasMoney() || wallet.getOther(person.getId()).isPresent())
                .ifPresent(wallet -> leave(wallet, person));
    }

    private User endInvitation(Wallet wallet, InvitationOutcome outcome) {

        User person = userService.getById(wallet.getInvited().getId());
        wallet.setInvited(null);
        eventPublisher.publishEvent(new WalletInvitationEnded(save(wallet), person, outcome));

        return person;
    }

    private Wallet save(Wallet wallet) {
        wallet.setUpdatedOn(LocalDateTime.now());

        return walletRepository.save(wallet);
    }

    private Wallet lockShared(User user, UUID walletId) {

        Wallet wallet = walletService.lockOwn(user, walletId);

        if (!wallet.isShared()) {
            throw notFound(walletId);
        }
        return wallet;
    }

    /** Together with those of their own, so nobody comes into two of them or uses this one while they leave. */
    private Optional<Wallet> lockWithOwn(User person, UUID walletId) {

        Optional<Wallet> wallet = walletRepository.findById(walletId);
        walletService.lockAll(Stream.concat(wallet.stream(), ownOf(person)).distinct().toList());

        return wallet;
    }

    private Stream<Wallet> ownOf(User person) {
        return walletRepository.findByOwnerUsername(person.getUsername()).stream();
    }

    /**
     * @param alone  the reason if nobody else is in the other one
     * @param shared the reason if somebody is
     */
    private void requireNoOther(User person, String alone, String shared) {
        walletRepository.findSharedOf(person.getId()).ifPresent(wallet -> {
            throw new RejectedException(null, wallet.getOther(person.getId()).isPresent() ? shared : alone,
                    wallet.getNickname());
        });
    }

    private static boolean isInvited(Wallet wallet, User person) {
        return wallet.getInvited() != null && wallet.getInvited().getId().equals(person.getId());
    }

    private static void requireInvited(Wallet wallet, User person) {
        if (!isInvited(wallet, person)) {
            throw noInvitation();
        }
    }

    private static RejectedException noInvitation() {
        return new RejectedException("This invitation is no longer open.");
    }

    private static NotFoundException notFound(UUID walletId) {
        return new NotFoundException("Wallet by id " + walletId + " not found");
    }
}
