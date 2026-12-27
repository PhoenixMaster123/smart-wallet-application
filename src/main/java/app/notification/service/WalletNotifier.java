package app.notification.service;

import app.event.InvitationOutcome;
import app.event.SharedWalletLeft;
import app.event.TransactionRecorded;
import app.event.WalletInvitationEnded;
import app.event.WalletInvitationSent;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.repository.WalletRepository;
import app.web.view.ViewFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Tells each of two people what the other one does with the wallet that they share. */
@Component
public class WalletNotifier {

    private static final String WALLETS_LINK = "/wallets";
    private static final String INVITATION_LINK = "/wallets#%s";
    private static final String PAYMENT_LINK = "/transactions/%s";

    private final NotificationCentre notificationCentre;
    private final NotificationRepository notificationRepository;
    private final WalletRepository walletRepository;
    private final TransactionService transactionService;
    private final ViewFormat format;

    @Autowired
    public WalletNotifier(NotificationCentre notificationCentre, NotificationRepository notificationRepository,
                          WalletRepository walletRepository, TransactionService transactionService,
                          ViewFormat format) {
        this.notificationCentre = notificationCentre;
        this.notificationRepository = notificationRepository;
        this.walletRepository = walletRepository;
        this.transactionService = transactionService;
        this.format = format;
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(WalletInvitationSent event) {

        // It may have been withdrawn right after that
        walletRepository.findById(event.walletId()).filter(wallet -> wallet.getInvited() != null).ifPresent(wallet ->
                tell(wallet.getInvited(), NotificationKind.WALLET_INVITATION,
                        "%s invites you to share %s".formatted(wallet.getOwner().getUsername(), wallet.getNickname()),
                        "Both of you can use the money in it. Join, or decline the invitation.", linkTo(wallet)));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(WalletInvitationEnded event) {

        Wallet wallet = event.wallet();

        // There is nothing left to do about it, so it should not count as unread
        notificationRepository.markAsRead(event.person().getId(), linkTo(wallet), LocalDateTime.now());

        // Whoever has withdrawn it knows that
        if (event.outcome() != InvitationOutcome.WITHDRAWN) {
            boolean joined = event.outcome() == InvitationOutcome.JOINED;

            tell(wallet.getOwner(), joined ? NotificationKind.WALLET_JOINED : NotificationKind.WALLET_DECLINED,
                    (joined ? "%s shares %s with you now" : "%s declined your invitation to %s").formatted(
                            event.person().getUsername(), wallet.getNickname()), null, WALLETS_LINK);
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SharedWalletLeft event) {
        tell(event.wallet().getOwner(), NotificationKind.WALLET_LEFT,
                "%s has left %s".formatted(event.person().getUsername(), event.wallet().getNickname()),
                "What is in it is yours now. You can invite somebody else.", WALLETS_LINK);
    }

    /** What comes from the reader or goes to them is in another wallet of theirs as well, so they know about it. */
    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TransactionRecorded event) {

        Transaction movement = transactionService.getById(event.transactionId());
        User reader = movement.getOwner();

        if (movement.getMadeBy() == null || reader.getUsername().equals(movement.getCounterparty())) {
            return;
        }

        String wallet = walletRepository.findById(UUID.fromString(movement.getWalletId())).orElseThrow().getNickname();
        List<String> details = new ArrayList<>();
        if (movement.getType() == TransactionType.WITHDRAWAL && !isOwnMove(movement)) {
            details.add("From %s.".formatted(wallet));
        }
        if (movement.getNote() != null) {
            details.add("“%s”".formatted(movement.getNote()));
        }

        notificationCentre.tell(reader, NotificationKind.WALLET_USED, describe(movement, wallet),
                details.isEmpty() ? null : String.join(" ", details),
                PAYMENT_LINK.formatted(movement.getId()), movement.getCreatedOn());
    }

    private String describe(Transaction movement, String wallet) {

        String person = movement.getMadeBy();
        String amount = format.exact(movement.getAmount(), movement.getCurrency());
        TransactionCategory category = TransactionCategory.of(movement);

        if (movement.getType() == TransactionType.DEPOSIT) {
            return category == TransactionCategory.TOP_UP || isOwnMove(movement)
                    ? "%s added %s to %s".formatted(person, amount, wallet)
                    : "%s sent %s to %s".formatted(movement.getCounterparty(), amount, wallet);
        }
        if (isOwnMove(movement)) {
            return "%s took %s out of %s".formatted(person, amount, wallet);
        }
        if (category == TransactionCategory.SUBSCRIPTION) {
            return "%s paid %s for a plan".formatted(person, amount);
        }
        return (category == TransactionCategory.TRANSFER ? "%s sent %s to %s" : "%s paid %s at %s")
                .formatted(person, amount, movement.getCounterparty());
    }

    /** Between this wallet and one that only they can use. */
    private static boolean isOwnMove(Transaction movement) {
        return movement.getMadeBy().equals(movement.getCounterparty());
    }

    private void tell(User person, NotificationKind kind, String title, String detail, String link) {
        notificationCentre.tell(person, kind, title, detail, link, LocalDateTime.now());
    }

    private static String linkTo(Wallet wallet) {
        return INVITATION_LINK.formatted(wallet.getId());
    }
}
