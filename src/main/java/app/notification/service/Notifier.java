package app.notification.service;

import app.budget.model.BudgetChange;
import app.budget.model.BudgetProgress;
import app.budget.model.BudgetState;
import app.budget.service.BudgetService;
import app.device.model.KnownBrowser;
import app.device.repository.KnownBrowserRepository;
import app.event.NewBrowserUsed;
import app.event.OrderedExchangeMade;
import app.event.PlanDue;
import app.event.PlanEnded;
import app.event.PlanRenewed;
import app.event.PocketInvitationEnded;
import app.event.PocketInvitationSent;
import app.event.PocketMemberLeft;
import app.event.RateReached;
import app.event.RequestAnswered;
import app.event.RequestSent;
import app.event.SavingFailed;
import app.event.ScheduleEnded;
import app.event.ScheduledTransferMade;
import app.event.SharedMoneyUsed;
import app.event.ShopCharged;
import app.event.TargetReached;
import app.event.TransactionRecorded;
import app.exchange.model.RateAlert;
import app.exchange.service.ExchangeRates;
import app.language.Money;
import app.language.Text;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.pocket.model.PocketMember;
import app.pocket.repository.PocketMemberRepository;
import app.pocket.repository.PocketRepository;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.repository.PaymentRequestRepository;
import app.schedule.model.ScheduledTransfer;
import app.subscription.model.NextPayment;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.transaction.model.Conversion;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
    private static final String SCHEDULES_LINK = "/scheduled";
    private static final String PLANS_LINK = "/subscriptions";
    private static final String POCKETS_LINK = "/pockets";
    private static final String INVITATION_LINK = "/pockets#%s";
    private static final String RATES_LINK = "/exchange";
    private static final String SECURITY_LINK = "/security";

    private final NotificationCentre notificationCentre;
    private final NotificationRepository notificationRepository;
    private final TransactionService transactionService;
    private final PaymentRequestRepository requestRepository;
    private final BudgetService budgetService;
    private final PocketRepository pocketRepository;
    private final PocketMemberRepository memberRepository;
    private final PlanRenewalService renewalService;
    private final KnownBrowserRepository browserRepository;

    @Autowired
    public Notifier(NotificationCentre notificationCentre, NotificationRepository notificationRepository,
                    TransactionService transactionService, PaymentRequestRepository requestRepository,
                    BudgetService budgetService, PocketRepository pocketRepository,
                    PocketMemberRepository memberRepository, PlanRenewalService renewalService,
                    KnownBrowserRepository browserRepository) {
        this.notificationCentre = notificationCentre;
        this.notificationRepository = notificationRepository;
        this.transactionService = transactionService;
        this.requestRepository = requestRepository;
        this.budgetService = budgetService;
        this.pocketRepository = pocketRepository;
        this.memberRepository = memberRepository;
        this.renewalService = renewalService;
        this.browserRepository = browserRepository;
    }

    /** What the other one does with a wallet for two is told by the {@link WalletNotifier}. */
    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TransactionRecorded event) {

        Transaction transaction = transactionService.getById(event.transactionId());
        boolean succeeded = transaction.getStatus() == TransactionStatus.SUCCEEDED;

        if (transaction.getType() == TransactionType.DEPOSIT) {
            if (succeeded && transaction.getCategory() == TransactionCategory.TRANSFER
                    && transaction.getMadeBy() == null) {
                tell(transaction, NotificationKind.MONEY_RECEIVED,
                        Text.of("%s sent you %s", transaction.getCounterparty(), amountOf(transaction)),
                        quote(transaction.getNote()));
            }
        } else if (succeeded) {
            budgetService.getChanges(transaction).forEach(change -> tell(transaction, change));
        } else if (transaction.getCard() != null) {
            tell(transaction, NotificationKind.CARD_DECLINED,
                    Text.of("Your card %s was declined", transaction.getCard().name()),
                    Text.of("%s at %s. %s.", amountOf(transaction), transaction.getCounterparty(),
                            reasonOf(transaction)));
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(ScheduledTransferMade event) {

        Transaction payment = transactionService.getById(event.transactionId());

        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            tell(payment, NotificationKind.SCHEDULE_PAID,
                    Text.of("%s went to %s as scheduled", amountOf(payment), payment.getCounterparty()),
                    quote(payment.getNote()));
        } else {
            tell(payment, NotificationKind.SCHEDULE_FAILED,
                    Text.of("%s to %s could not be sent as scheduled", amountOf(payment), payment.getCounterparty()),
                    reasonOf(payment));
        }
    }

    /** Whoever pays with a card knows it. That a shop has charged it by itself is news. */
    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(ShopCharged event) {

        Transaction payment = transactionService.getById(event.transactionId());

        tell(payment, NotificationKind.SHOP_CHARGED,
                Text.of("%s has charged %s", payment.getCounterparty(), amountOf(payment)),
                Text.of("Your card %s has paid it, like %s.",
                        payment.getCard().name(), Text.inSentence(event.frequency().getLabel())));
    }

    /** Money that only moves to one's own pocket is no news, unless it did not. */
    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SavingFailed event) {

        Transaction movement = transactionService.getById(event.transactionId());

        tell(movement, NotificationKind.SAVING_FAILED,
                Text.of("%s could not be put into %s", amountOf(movement), movement.getCounterparty()),
                reasonOf(movement));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(OrderedExchangeMade event) {

        Transaction payment = transactionService.getById(event.transactionId());
        Conversion got = payment.getConversion();

        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            tell(payment, NotificationKind.EXCHANGE_DONE,
                    Text.of("%s was exchanged for %s", amountOf(payment), new Money(got.amount(), got.currency())),
                    Text.of("The rate got to 1 %s = %s %s.",
                            payment.getCurrency(), ExchangeRates.shorten(got.rate()), got.currency()));
        } else {
            tell(payment, NotificationKind.EXCHANGE_FAILED,
                    Text.of("%s could not be exchanged for %s", amountOf(payment), got.currency()),
                    Text.of("%s. It is not tried again.", reasonOf(payment)));
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TargetReached event) {

        // It may have been closed right after that
        pocketRepository.findById(event.pocketId()).ifPresent(pocket ->
                tell(pocket.getOwner(), NotificationKind.TARGET_REACHED,
                        Text.of("%s has reached its target", pocket.getName()),
                        Text.of("You have the %s you wanted. Nothing more goes in by itself.",
                                new Money(pocket.getTargetAmount(), pocket.getWallet().getCurrency())),
                        POCKETS_LINK, LocalDateTime.now()));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PocketInvitationSent event) {

        // It may have been withdrawn right after that
        memberRepository.findById(event.memberId()).filter(PocketMember::isInvited).ifPresent(member ->
                tell(member.getPerson(), NotificationKind.POCKET_INVITATION,
                        Text.of("%s invites you to save for %s", ownerOf(member), nameOf(member)),
                        Text.of("Join, or decline the invitation."), linkTo(member), LocalDateTime.now()));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PocketInvitationEnded event) {

        PocketMember member = event.member();
        User owner = member.getPocket().getOwner();
        String person = member.getPerson().getUsername();

        // There is nothing left to do about it, so it should not count as unread
        notificationRepository.markAsRead(member.getPerson().getId(), linkTo(member), LocalDateTime.now());

        switch (event.outcome()) {
            case JOINED -> tell(owner, NotificationKind.POCKET_JOINED,
                    Text.of("%s saves for %s with you now", person, nameOf(member)), null,
                    POCKETS_LINK, LocalDateTime.now());
            case DECLINED -> tell(owner, NotificationKind.POCKET_DECLINED,
                    Text.of("%s declined your invitation to %s", person, nameOf(member)), null,
                    POCKETS_LINK, LocalDateTime.now());
            default -> { }  // Whoever has withdrawn it knows that
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PocketMemberLeft event) {

        PocketMember member = event.member();

        tell(member.getPocket().getOwner(), NotificationKind.POCKET_LEFT,
                Text.of("%s no longer saves for %s", member.getPerson().getUsername(), nameOf(member)),
                member.hasMoney() ? Text.of("%s of theirs is still in it. They get it back when you close it.",
                        remainingOf(member)) : null,
                POCKETS_LINK, LocalDateTime.now());
    }

    /** What others add to a pocket is news like any money that arrives. That theirs is used is news for them. */
    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SharedMoneyUsed event) {

        PocketMember member = event.member();

        tell(member.getPerson(), NotificationKind.POCKET_USED,
                Text.of("%s has taken %s out of %s", ownerOf(member), moneyIn(member, event.amount()), nameOf(member)),
                Text.of("%s of yours is still in it.", remainingOf(member)), POCKETS_LINK, LocalDateTime.now());
    }

    private static String ownerOf(PocketMember member) {
        return member.getPocket().getOwner().getUsername();
    }

    private static String nameOf(PocketMember member) {
        return member.getPocket().getName();
    }

    private static Money remainingOf(PocketMember member) {
        return moneyIn(member, member.getRemaining());
    }

    private static Money moneyIn(PocketMember member, BigDecimal amount) {
        return new Money(amount, member.getPocket().getWallet().getCurrency());
    }

    private static String linkTo(PocketMember member) {
        return INVITATION_LINK.formatted(member.getId());
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(ScheduleEnded event) {

        ScheduledTransfer transfer = event.transfer();

        tell(transfer.getOwner(), NotificationKind.SCHEDULE_ENDED,
                Text.of("%s to %s is no longer scheduled",
                        new Money(transfer.getAmount(), transfer.getWallet().getCurrency()),
                        transfer.getRecipient().getUsername()),
                Text.of("They have closed their account."), SCHEDULES_LINK, LocalDateTime.now());
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(RequestSent event) {

        PaymentRequest request = getRequest(event.requestId());

        tell(request.getPayer(), NotificationKind.REQUEST_RECEIVED,
                Text.of("%s asks you for %s", request.getRequester().getUsername(), amountOf(request)),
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
                    Text.of("%s declined your request for %s", request.getPayer().getUsername(), amountOf(request)),
                    quote(request.getNote()), linkTo(request), request.getAnsweredOn());
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PlanDue event) {

        Subscription plan = renewalService.getById(event.subscriptionId());
        String name = plan.getType().getDisplayName();
        LocalDate day = plan.getExpiryOn().toLocalDate();

        if (plan.isRenewalAllowed()) {
            tell(plan, NotificationKind.PLAN_DUE, Text.of("Your %s plan renews on %s", name, day),
                    describe(renewalService.getNextPayment(plan)));
        } else {
            tell(plan, NotificationKind.PLAN_DUE, Text.of("Your %s plan ends on %s", name, day),
                    Text.of("You have the %s plan from then on. Turn on the renewal to keep %s.",
                            SubscriptionType.DEFAULT.getDisplayName(), name));
        }
    }

    private static Text describe(NextPayment payment) {

        String sentence = "%s will be taken from %s.";
        if (payment.isFrozen()) {
            sentence = "%s will be taken from %s. It is still frozen.";
        } else if (!payment.isCovered()) {
            sentence = "%s will be taken from %s. There is not enough in it yet.";
        }

        return Text.of(sentence, new Money(payment.price(), ExchangeRates.EURO), payment.wallet().getNickname());
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PlanRenewed event) {

        Subscription plan = renewalService.getById(event.subscriptionId());
        Transaction payment = transactionService.getById(event.transactionId());

        tell(payment, NotificationKind.PLAN_RENEWED,
                Text.of("Your %s plan goes on until %s",
                        plan.getType().getDisplayName(), plan.getExpiryOn().toLocalDate()),
                Text.of("%s was paid for it.", amountOf(payment)));
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(PlanEnded event) {

        Subscription plan = renewalService.getById(event.subscriptionId());
        Text title = Text.of("Your %s plan has ended", plan.getType().getDisplayName());
        String now = SubscriptionType.DEFAULT.getDisplayName();

        if (event.transactionId() == null) {
            tell(plan, NotificationKind.PLAN_ENDED, title, Text.of("You have the %s plan now.", now));
        } else {
            Transaction payment = transactionService.getById(event.transactionId());
            tell(plan, NotificationKind.PLAN_UNPAID, title, Text.of(
                    "%s could not be paid: %s. You have the %s plan now.", amountOf(payment), reasonOf(payment), now));
        }
    }

    @Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(NewBrowserUsed event) {

        KnownBrowser browser = browserRepository.findById(event.browserId()).orElseThrow();

        tell(browser.getOwner(), NotificationKind.NEW_BROWSER,
                Text.of("New login with %s", event.browser().getLabel()),
                Text.of("If that was not you, change your password."), SECURITY_LINK, browser.getLastLogin());
    }

    private PaymentRequest getRequest(UUID id) {
        return requestRepository.findById(id).orElseThrow();
    }

    /**
     * The alert is deleted in the same transaction. So unlike the others, this does not wait for
     * its end: either both happen or none, and nobody is told twice or not at all.
     */
    @EventListener
    public void on(RateReached event) {

        RateAlert alert = event.alert();

        tell(alert.getOwner(), NotificationKind.RATE_REACHED,
                Text.of("1 %s is %s %s now",
                        alert.getFromCurrency(), ExchangeRates.shorten(event.rate()), alert.getToCurrency()),
                Text.of(alert.isRising() ? "You wanted to know when it rises to %s."
                        : "You wanted to know when it falls to %s.", alert.getTarget()),
                RATES_LINK, LocalDateTime.now());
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

        Text name = Text.inSentence(budget.getName());
        boolean close = news == NotificationKind.BUDGET_CLOSE;

        tell(payment.getOwner(), news,
                close ? Text.of("You have used %d%% of your budget for %s", budget.getPercent(), name)
                        : Text.of("Your budget for %s is used up", name),
                Text.of(close ? "%s of %s left this month" : "You have spent %s of %s this month",
                        new Money(close ? budget.getLeft() : budget.spent(), ExchangeRates.EURO),
                        new Money(budget.limit(), ExchangeRates.EURO)),
                BUDGETS_LINK, payment.getCreatedOn());
    }

    private static NotificationKind newsOf(BudgetState state) {
        return switch (state) {
            case FINE -> null;
            case CLOSE -> NotificationKind.BUDGET_CLOSE;
            case USED_UP, EXCEEDED -> NotificationKind.BUDGET_REACHED;
        };
    }

    private void tell(Transaction about, NotificationKind kind, Text title, Text detail) {
        tell(about.getOwner(), kind, title, detail, PAYMENT_LINK.formatted(about.getId()), about.getCreatedOn());
    }

    private void tell(Subscription plan, NotificationKind kind, Text title, Text detail) {
        tell(plan.getOwner(), kind, title, detail, PLANS_LINK, LocalDateTime.now());
    }

    private void tell(User owner, NotificationKind kind, Text title, Text detail, String link,
                      LocalDateTime createdOn) {
        notificationCentre.tell(owner, kind, title, detail, link, createdOn);
    }

    private static Money amountOf(Transaction transaction) {
        return new Money(transaction.getAmount(), transaction.getCurrency());
    }

    private static Money amountOf(PaymentRequest request) {
        return new Money(request.getAmount(), request.getWallet().getCurrency());
    }

    private static Text reasonOf(Transaction failed) {
        return Text.reason(failed.getFailureReason(), failed.getCounterparty());
    }

    private static Text quote(String note) {
        return note == null ? null : Text.of("“%s”", note);
    }
}
