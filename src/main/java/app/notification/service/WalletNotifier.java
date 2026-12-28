package app.notification.service;

import app.event.InvitationOutcome;
import app.event.SharedWalletLeft;
import app.event.TransactionRecorded;
import app.event.WalletInvitationEnded;
import app.event.WalletInvitationSent;
import app.language.Money;
import app.language.Text;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.repository.WalletRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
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

    @Autowired
    public WalletNotifier(NotificationCentre notificationCentre, NotificationRepository notificationRepository,
                          WalletRepository walletRepository, TransactionService transactionService) {
        this.notificationCentre = notificationCentre;
        this.notificationRepository = notificationRepository;
        this.walletRepository = walletRepository;
        this.transactionService = transactionService;
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(WalletInvitationSent event) {

        // It may have been withdrawn right after that
        walletRepository.findById(event.walletId()).filter(wallet -> wallet.getInvited() != null).ifPresent(wallet ->
                tell(wallet.getInvited(), NotificationKind.WALLET_INVITATION,
                        Text.of("%s invites you to share %s", wallet.getOwner().getUsername(), wallet.getNickname()),
                        Text.of("Both of you can use the money in it. Join, or decline the invitation."),
                        linkTo(wallet)));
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
                    Text.of(joined ? "%s shares %s with you now" : "%s declined your invitation to %s",
                            event.person().getUsername(), wallet.getNickname()), null, WALLETS_LINK);
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SharedWalletLeft event) {
        tell(event.wallet().getOwner(), NotificationKind.WALLET_LEFT,
                Text.of("%s has left %s", event.person().getUsername(), event.wallet().getNickname()),
                Text.of("What is in it is yours now. You can invite somebody else."), WALLETS_LINK);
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

        notificationCentre.tell(reader, NotificationKind.WALLET_USED, describe(movement, wallet),
                getDetail(movement, wallet),
                PAYMENT_LINK.formatted(movement.getId()), movement.getCreatedOn());
    }

    /** Where it came from, if the title does not say that, and the note. */
    private static Text getDetail(Transaction movement, String wallet) {

        String note = movement.getNote();

        if (movement.getType() == TransactionType.WITHDRAWAL && !isOwnMove(movement)) {
            return note == null ? Text.of("wallet|From %s.", wallet) : Text.of("wallet|From %s. “%s”", wallet, note);
        }
        return note == null ? null : Text.of("“%s”", note);
    }

    private static Text describe(Transaction movement, String wallet) {

        String person = movement.getMadeBy();
        Money amount = new Money(movement.getAmount(), movement.getCurrency());
        TransactionCategory category = TransactionCategory.of(movement);

        if (movement.getType() == TransactionType.DEPOSIT) {
            return category == TransactionCategory.TOP_UP || isOwnMove(movement)
                    ? Text.of("wallet|%s added %s to %s", person, amount, wallet)
                    : Text.of("wallet|%s sent %s to %s", movement.getCounterparty(), amount, wallet);
        }
        if (isOwnMove(movement)) {
            return Text.of("%s took %s out of %s", person, amount, wallet);
        }
        if (category == TransactionCategory.SUBSCRIPTION) {
            return Text.of("%s paid %s for a plan", person, amount);
        }
        return Text.of(category == TransactionCategory.TRANSFER ? "%s sent %s to %s" : "%s paid %s at %s",
                person, amount, movement.getCounterparty());
    }

    /** Between this wallet and one that only they can use. */
    private static boolean isOwnMove(Transaction movement) {
        return movement.getMadeBy().equals(movement.getCounterparty());
    }

    private void tell(User person, NotificationKind kind, Text title, Text detail, String link) {
        notificationCentre.tell(person, kind, title, detail, link, LocalDateTime.now());
    }

    private static String linkTo(Wallet wallet) {
        return INVITATION_LINK.formatted(wallet.getId());
    }
}
