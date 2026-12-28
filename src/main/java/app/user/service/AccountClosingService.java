package app.user.service;

import app.card.service.CardService;
import app.event.AccountClosed;
import app.exception.RejectedException;
import app.exchange.service.ExchangeOrderService;
import app.group.service.GroupService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.pocket.service.SharedPocketService;
import app.request.service.PaymentRequestService;
import app.schedule.service.ScheduledTransferService;
import app.subscription.service.SubscriptionService;
import app.user.model.BeforeClosing;
import app.user.model.User;
import app.user.model.UserRole;
import app.user.repository.UserRepository;
import app.wallet.model.Wallet;
import app.wallet.service.SharedWalletService;
import app.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Closes accounts for good. What others still need of them stays: the payments, and the username in them. */
@Service
public class AccountClosingService {

    private final UserService userService;
    private final UserRepository userRepository;
    private final CardService cardService;
    private final PocketService pocketService;
    private final SharedPocketService sharedPocketService;
    private final GroupService groupService;
    private final PaymentRequestService requestService;
    private final ScheduledTransferService scheduleService;
    private final ExchangeOrderService orderService;
    private final SubscriptionService subscriptionService;
    private final SharedWalletService sharedWalletService;
    private final WalletService walletService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public AccountClosingService(UserService userService, UserRepository userRepository, CardService cardService,
                                 PocketService pocketService, SharedPocketService sharedPocketService,
                                 GroupService groupService, PaymentRequestService requestService,
                                 ScheduledTransferService scheduleService, ExchangeOrderService orderService,
                                 SubscriptionService subscriptionService, SharedWalletService sharedWalletService,
                                 WalletService walletService, PasswordEncoder passwordEncoder,
                                 ApplicationEventPublisher eventPublisher) {
        this.userService = userService;
        this.userRepository = userRepository;
        this.cardService = cardService;
        this.pocketService = pocketService;
        this.sharedPocketService = sharedPocketService;
        this.groupService = groupService;
        this.requestService = requestService;
        this.scheduleService = scheduleService;
        this.orderService = orderService;
        this.subscriptionService = subscriptionService;
        this.sharedWalletService = sharedWalletService;
        this.walletService = walletService;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
    }

    public BeforeClosing getLeftToDo(User user) {
        // The other one can go on using what they share
        Predicate<Wallet> shared = wallet -> wallet.getOther(user.getId()).isPresent();

        return new BeforeClosing(
                user.getWallets().stream().filter(Wallet::hasMoney).filter(shared.negate()).toList(),
                pocketService.getAll(user.getId()).stream().filter(Pocket::hasMoney).toList(),
                isAdmin(user) && userRepository.countByRoleAndActiveTrueAndIdNot(UserRole.ADMIN, user.getId()) == 0,
                sharedPocketService.getWithMoneyOf(user.getId()),
                groupService.getAll(user.getId()).stream().filter(group -> !group.isEven()).toList(),
                user.getWallets().stream().filter(shared).toList());
    }

    /**
     * Either all of it happens or nothing. The wallets come last, like everywhere else: whoever is in the middle of a
     * payment finishes it first, and whoever comes later finds them closed.
     */
    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void close(User user, String password) {

        UUID id = user.getId();
        User leaving = userService.requirePassword(id, password, "password");

        cardService.deleteAllOf(id);
        sharedPocketService.leaveAllOf(id);
        List<Pocket> pockets = pocketService.closeAllOf(id);
        groupService.leaveAllOf(id);
        requestService.endAllOf(id);
        scheduleService.endAllOf(id);
        orderService.cancelAllOf(id);
        subscriptionService.endFor(leaving);
        sharedWalletService.leaveAllOf(leaving);
        List<Wallet> wallets = walletService.closeAllOf(leaving);
        // Two who leave at the same moment would otherwise both count on the other one
        boolean onlyAdmin = isAdmin(leaving) && userRepository.lockActiveAdmins().stream()
                .allMatch(admin -> admin.getId().equals(id));

        if (!new BeforeClosing(wallets, pockets, onlyAdmin, List.of(), List.of(), List.of()).isNothing()) {
            throw new RejectedException("Your account is still open. There is something left to do first.");
        }

        forget(leaving);
        eventPublisher.publishEvent(new AccountClosed(id));
    }

    private static boolean isAdmin(User user) {
        return user.getRole() == UserRole.ADMIN;
    }

    /** Only the username stays, so nobody else can be taken for them. */
    private void forget(User user) {

        LocalDateTime now = LocalDateTime.now();

        user.setFirstName(null);
        user.setLastName(null);
        user.setEmail(null);
        user.setProfilePicture(null);
        user.setLanguage(null);
        user.setCountry(null);
        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setRole(UserRole.USER);
        user.setActive(false);
        user.setClosedOn(now);
        user.setUpdatedOn(now);

        userRepository.save(user);
    }
}
