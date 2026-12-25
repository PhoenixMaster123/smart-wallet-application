package app.notification.service;

import app.budget.model.BudgetChange;
import app.budget.model.BudgetProgress;
import app.budget.model.BudgetState;
import app.budget.service.BudgetService;
import app.event.RequestAnswered;
import app.event.RequestSent;
import app.event.ScheduledTransferMade;
import app.event.TransactionRecorded;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.repository.PaymentRequestRepository;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.view.ViewFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

/**
 * Tells people what happened without them, or what they should not miss.
 * It waits until the change is certain and works in threads of its own, so a
 * payment never feels it if this fails or takes long.
 */
@Component
public class Notifier {

    private static final String PAYMENT_LINK = "/transactions/%s";
    private static final String REQUEST_LINK = "/requests#%s";
    private static final String BUDGETS_LINK = "/budgets";

    private final NotificationRepository notificationRepository;
    private final TransactionService transactionService;
    private final PaymentRequestRepository requestRepository;
    private final BudgetService budgetService;
    private final ViewFormat format;

    @Autowired
    public Notifier(NotificationRepository notificationRepository, TransactionService transactionService,
                    PaymentRequestRepository requestRepository, BudgetService budgetService, ViewFormat format) {
        this.notificationRepository = notificationRepository;
        this.transactionService = transactionService;
        this.requestRepository = requestRepository;
        this.budgetService = budgetService;
        this.format = format;
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TransactionRecorded event) {

        Transaction transaction = transactionService.getById(event.transactionId());
        boolean succeeded = transaction.getStatus() == TransactionStatus.SUCCEEDED;

        if (transaction.getType() == TransactionType.DEPOSIT) {
            if (succeeded && transaction.getCategory() == TransactionCategory.TRANSFER) {
                tell(transaction, NotificationKind.MONEY_RECEIVED,
                        "%s sent you %s".formatted(transaction.getCounterparty(), amountOf(transaction)),
                        quote(transaction.getNote()));
            }
        } else if (succeeded) {
            budgetService.getChanges(transaction).forEach(change -> tell(transaction, change));
        } else if (transaction.getCard() != null) {
            tell(transaction, NotificationKind.CARD_DECLINED,
                    "Your card %s was declined".formatted(transaction.getCard().name()),
                    "%s at %s. %s.".formatted(amountOf(transaction), transaction.getCounterparty(),
                            transaction.getFailureReason()));
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(ScheduledTransferMade event) {

        Transaction payment = transactionService.getById(event.transactionId());

        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            tell(payment, NotificationKind.SCHEDULE_PAID,
                    "%s went to %s as scheduled".formatted(amountOf(payment), payment.getCounterparty()),
                    quote(payment.getNote()));
        } else {
            tell(payment, NotificationKind.SCHEDULE_FAILED,
                    "%s to %s could not be sent as scheduled".formatted(amountOf(payment), payment.getCounterparty()),
                    payment.getFailureReason());
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(RequestSent event) {

        PaymentRequest request = getRequest(event.requestId());

        tell(request.getPayer(), NotificationKind.REQUEST_RECEIVED,
                "%s asks you for %s".formatted(request.getRequester().getUsername(), amountOf(request)),
                quote(request.getNote()), linkTo(request), request.getCreatedOn());
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(RequestAnswered event) {

        PaymentRequest request = getRequest(event.requestId());

        // There is nothing left to do about it, so it should not count as unread
        notificationRepository.markAsRead(request.getPayer().getId(), linkTo(request), request.getAnsweredOn());

        // If it was paid, the money that arrives is the news
        if (request.getStatus() == PaymentRequestStatus.DECLINED) {
            tell(request.getRequester(), NotificationKind.REQUEST_DECLINED,
                    "%s declined your request for %s".formatted(request.getPayer().getUsername(), amountOf(request)),
                    quote(request.getNote()), linkTo(request), request.getAnsweredOn());
        }
    }

    private PaymentRequest getRequest(UUID id) {
        return requestRepository.findById(id).orElseThrow();
    }

    private static String linkTo(PaymentRequest request) {
        return REQUEST_LINK.formatted(request.getId());
    }

    /** Only the payment that takes a budget to its next level is worth a word. */
    private void tell(Transaction payment, BudgetChange change) {

        BudgetProgress budget = change.after();
        NotificationKind news = newsOf(budget.getState());

        if (news == null || news == newsOf(change.before().getState())) {
            return;
        }

        String name = budget.getName().toLowerCase(Locale.ENGLISH);
        boolean close = news == NotificationKind.BUDGET_CLOSE;

        tell(payment.getOwner(), news,
                close ? "You have used %d%% of your budget for %s".formatted(budget.getPercent(), name)
                        : "Your budget for %s is used up".formatted(name),
                (close ? "%s of %s left this month" : "You have spent %s of %s this month").formatted(
                        format.euro(close ? budget.getLeft() : budget.spent()), format.euro(budget.limit())),
                BUDGETS_LINK, payment.getCreatedOn());
    }

    private static NotificationKind newsOf(BudgetState state) {
        return switch (state) {
            case FINE -> null;
            case CLOSE -> NotificationKind.BUDGET_CLOSE;
            case USED_UP, EXCEEDED -> NotificationKind.BUDGET_REACHED;
        };
    }

    private void tell(Transaction about, NotificationKind kind, String title, String detail) {
        tell(about.getOwner(), kind, title, detail, PAYMENT_LINK.formatted(about.getId()), about.getCreatedOn());
    }

    private void tell(User owner, NotificationKind kind, String title, String detail, String link,
                      LocalDateTime createdOn) {
        notificationRepository.save(Notification.builder()
                .owner(owner)
                .kind(kind)
                .title(title)
                .detail(detail)
                .link(link)
                .createdOn(createdOn)
                .build());
    }

    private String amountOf(Transaction transaction) {
        return format.money(transaction.getAmount(), transaction.getCurrency());
    }

    private String amountOf(PaymentRequest request) {
        return format.money(request.getAmount(), request.getWallet().getCurrency());
    }

    private static String quote(String note) {
        return note == null ? null : "“%s”".formatted(note);
    }
}
