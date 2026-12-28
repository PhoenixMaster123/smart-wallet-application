package app.notification;

import app.CommittedChanges;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.device.model.Browser;
import app.device.service.KnownBrowsers;
import app.exchange.model.ExchangeOrder;
import app.exchange.model.RateAlert;
import app.exchange.repository.ExchangeOrderRepository;
import app.exchange.repository.RateAlertRepository;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.RateAlertService;
import app.job.PlanRenewalJob;
import app.job.RecurringPaymentJob;
import app.job.SavingJob;
import app.job.ScheduledTransferJob;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.service.NotificationCentre;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.pocket.service.SavingService;
import app.request.model.PaymentRequest;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import app.web.dto.AskRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.PayRequest;
import app.web.dto.PocketRequest;
import app.web.dto.SavingRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.SplitRequest;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** What people are told about, after it has happened. Everybody has €20.00. */
@ExtendWith(OutputCaptureExtension.class)
public class NotifierTests extends CommittedChanges {

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private CardService cardService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ScheduledTransferJob job;

    @Autowired
    private RecurringPaymentService recurringService;

    @Autowired
    private RecurringPaymentJob recurringJob;

    @Autowired
    private BlockedShopService blockedShopService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private SavingService savingService;

    @Autowired
    private SavingJob savingJob;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private PlanRenewalService renewalService;

    @Autowired
    private PlanRenewalJob renewalJob;

    @Autowired
    private KnownBrowsers knownBrowsers;

    @Autowired
    private RateAlertRepository alertRepository;

    @Autowired
    private RateAlertService alertService;

    @Autowired
    private ExchangeOrderRepository orderRepository;

    @Autowired
    private ExchangeOrderService orderService;

    @Autowired
    private ViewFormat format;

    @Autowired
    private TransactionTemplate inTransaction;

    private User dora;

    private User emil;

    /** How many listeners are meant to fail. */
    private int errors;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
    }

    /** They run in threads of their own, so what they throw only shows in the log. */
    @AfterEach
    void nothingElseWentWrong(CapturedOutput output) {
        waitForNotifications();
        assertThat(output.getAll().split("Unexpected exception occurred invoking async method", -1))
                .hasSize(1 + errors);
    }

    private Transaction send(User from, User to, String amount, String note) {
        return walletService.transfer(from, TransferRequest.builder()
                .walletId(walletOf(from)).recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).note(note).build());
    }

    private Card cardOf(User user) {
        return cardService.create(user, CardRequest.builder()
                .name("Online").wallet(walletOf(user)).colour(CardColour.IRIS).build());
    }

    private Transaction buy(User user, Card card, Shop shop, String amount) {
        return cardService.pay(user, card.getId(), shop, new BigDecimal(amount));
    }

    /** What this person was told so far, the latest first. */
    private List<Notification> toldTo(User user) {
        waitForNotifications();
        return notificationCentre.getLatest(user.getId());
    }

    private Transaction latestOf(User user) {
        return transactionService.getLatestByUserId(user.getId(), 1).get(0);
    }

    @Test
    @DisplayName("Whoever gets money is told, and the notification leads to the payment")
    void whenMoneyArrives_thenTheOneWhoGotItIsTold() {
        send(dora, emil, "5", "Pizza night");

        assertThat(toldTo(emil)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.MONEY_RECEIVED);
            assertThat(notification.getTitle()).isEqualTo("dora2026 sent you €5.00");
            assertThat(notification.getDetail()).isEqualTo("“Pizza night”");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(emil).getId());
            assertThat(notification.getReadOn()).isNull();
        });
        assertThat(toldTo(dora)).isEmpty();
    }

    @Test
    @DisplayName("Whoever reads it later may read another language than the one who has caused it")
    void whenANotificationIsReadInAnotherLanguage_thenItIsInThatLanguage() {
        send(dora, emil, "5", "Pizza night");
        Notification told = toldTo(emil).get(0);

        LocaleContextHolder.setLocale(Locale.GERMAN);
        try {
            assertThat(format.text(told.getTitleText(), told.getTitle())).isEqualTo("dora2026 hat dir 5,00\u00a0€ gesendet");
            assertThat(format.text(told.getDetailText(), told.getDetail())).isEqualTo("„Pizza night“");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    @DisplayName("What somebody does alone, and what the page already says, is no news")
    void whenNobodyElseIsInvolved_thenNobodyIsTold() {
        walletService.topUp(dora, walletOf(dora), new BigDecimal("10"));
        assertThat(send(dora, emil, "500", null).getStatus()).isEqualTo(TransactionStatus.FAILED);

        assertThat(toldTo(dora)).isEmpty();
        assertThat(toldTo(emil)).isEmpty();
    }

    @Test
    void whenMoneyDoesNotArrive_thenNobodyIsTold() {
        walletService.setFrozen(emil, walletOf(emil), true);

        Transaction refused = walletService.credit(emil, walletOf(emil), new BigDecimal("5"),
                new Purpose("Transfer", TransactionCategory.TRANSFER, "dora2026", null, null, null, null));

        assertThat(refused.getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(toldTo(emil)).isEmpty();
    }

    @Test
    void whenSomebodyAsksForMoney_andItIsDeclined_thenBothAreTold() {
        PaymentRequest request = ask(dora, emil, "12.50", "Concert");

        assertThat(toldTo(emil)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.REQUEST_RECEIVED);
            assertThat(notification.getTitle()).isEqualTo("dora2026 asks you for €12.50");
            assertThat(notification.getDetail()).isEqualTo("“Concert”");
            assertThat(notification.getLink()).isEqualTo("/requests#" + request.getId());
        });
        assertThat(toldTo(dora)).isEmpty();

        requestService.decline(emil, request.getId());

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.REQUEST_DECLINED);
            assertThat(notification.getTitle()).isEqualTo("emil2026 declined your request for €12.50");
            assertThat(notification.getDetail()).isEqualTo("“Concert”");
            assertThat(notification.getLink()).isEqualTo("/requests#" + request.getId());
            assertThat(notification.isUnread()).isTrue();
        });
        assertThat(toldTo(emil)).hasSize(1);
    }

    @Test
    @DisplayName("Nobody has to look at a request any more once it is paid, declined or taken back")
    void whenARequestIsAnswered_thenItIsNoLongerUnread() {
        PaymentRequest paid = ask(dora, emil, "7", "Taxi");
        PaymentRequest declined = ask(dora, emil, "8", null);
        PaymentRequest cancelled = ask(dora, emil, "9", null);
        ask(dora, emil, "10", null);
        assertThat(toldTo(emil)).hasSize(4).allMatch(Notification::isUnread);

        requestService.pay(emil, paid.getId(), PayRequest.builder().wallet(walletOf(emil)).build());
        requestService.decline(emil, declined.getId());
        requestService.cancel(dora, cancelled.getId());

        assertThat(toldTo(emil)).extracting(Notification::getTitle, Notification::getDetail, Notification::isUnread)
                .containsExactly(
                        tuple("dora2026 asks you for €10.00", null, true),
                        tuple("dora2026 asks you for €9.00", null, false),
                        tuple("dora2026 asks you for €8.00", null, false),
                        tuple("dora2026 asks you for €7.00", "“Taxi”", false));
        assertThat(toldTo(dora)).extracting(Notification::getTitle, Notification::isUnread).containsExactly(
                tuple("emil2026 declined your request for €8.00", true), tuple("emil2026 sent you €7.00", true));
    }

    @Test
    void whenABillIsSplit_thenEverybodyIsToldTheirShare() {
        User fani = register("fani2026");
        requestService.split(dora, SplitRequest.builder().amount(new BigDecimal("30")).people("emil2026, fani2026")
                .sharing(true).wallet(walletOf(dora)).note("Dinner").build());

        assertThat(toldTo(emil)).extracting(Notification::getTitle).containsExactly("dora2026 asks you for €10.00");
        assertThat(toldTo(fani)).extracting(Notification::getTitle).containsExactly("dora2026 asks you for €10.00");
    }

    @Test
    @DisplayName("Whoever has the password of somebody else cannot use it without them noticing")
    void whenSomebodyLogsInWithANewBrowser_thenTheyAreTold() {
        String phone = UUID.randomUUID().toString();
        knownBrowsers.loggedIn(dora.getId(), UUID.randomUUID().toString(), new Browser("Chrome", "Windows", false));
        assertThat(toldTo(dora)).isEmpty();

        knownBrowsers.loggedIn(dora.getId(), phone, new Browser("Firefox", "Android", true));
        knownBrowsers.loggedIn(dora.getId(), phone, new Browser("Firefox", "Android", true));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.NEW_BROWSER);
            assertThat(notification.getTitle()).isEqualTo("New login with Firefox on Android");
            assertThat(notification.getDetail()).isEqualTo("If that was not you, change your password.");
            assertThat(notification.getLink()).isEqualTo("/security");
            assertThat(notification.getReadOn()).isNull();
        });
        assertThat(toldTo(emil)).isEmpty();
    }

    @Test
    @DisplayName("Two logins at the same moment make one browser and one notification")
    void whenABrowserLogsInTwiceAtOnce_thenItIsStoredOnce() throws Exception {
        String phone = UUID.randomUUID().toString();
        Callable<Boolean> login = () -> {
            knownBrowsers.loggedIn(dora.getId(), phone, new Browser("Firefox", "Android", true));
            return true;
        };
        knownBrowsers.loggedIn(dora.getId(), UUID.randomUUID().toString(), new Browser("Chrome", "Windows", false));

        assertThat(atOnce(List.of(orNull(login), orNull(login), orNull(login)))).contains(true);

        assertThat(toldTo(dora)).hasSize(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from known_browser b join users u on b.owner_id = u.id "
                + "where u.username = 'dora2026'", Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("A shop does not say why a card was declined, so the notification does")
    void whenACardIsDeclined_thenItsOwnerIsToldWhy() {
        Card card = cardOf(dora);
        buy(dora, card, Shop.CORNER_MARKET, "4");
        assertThat(toldTo(dora)).isEmpty();

        buy(dora, card, Shop.CORNER_MARKET, "400");
        cardService.setFrozen(dora, card.getId(), true);
        buy(dora, card, Shop.CORNER_MARKET, "3");

        assertThat(toldTo(dora)).extracting(Notification::getKind, Notification::getTitle, Notification::getDetail)
                .containsExactly(
                        tuple(NotificationKind.CARD_DECLINED,
                                "Your card Online was declined", "€3.00 at Corner Market. Card is frozen."),
                        tuple(NotificationKind.CARD_DECLINED,
                                "Your card Online was declined", "€400.00 at Corner Market. Not enough funds."));
        assertThat(toldTo(dora).get(0).getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
    }

    @Test
    @DisplayName("Once when a budget gets close, and once when it is used up")
    void whenPaymentsReachABudget_thenItsOwnerIsToldOnceForEachLevel() {
        budget(dora, TransactionCategory.GROCERIES, "10");
        Card card = cardOf(dora);

        buy(dora, card, Shop.CORNER_MARKET, "7.99");
        assertThat(toldTo(dora)).isEmpty();

        buy(dora, card, Shop.CORNER_MARKET, "0.51");
        buy(dora, card, Shop.CORNER_MARKET, "0.50");
        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.BUDGET_CLOSE);
            assertThat(notification.getTitle()).isEqualTo("You have used 85% of your budget for groceries");
            assertThat(notification.getDetail()).isEqualTo("€1.50 of €10.00 left this month");
            assertThat(notification.getLink()).isEqualTo("/budgets");
        });

        buy(dora, card, Shop.CORNER_MARKET, "1.00");
        buy(dora, card, Shop.CORNER_MARKET, "2.00");
        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.BUDGET_REACHED);
            assertThat(notification.getTitle()).isEqualTo("Your budget for groceries is used up");
            assertThat(notification.getDetail()).isEqualTo("You have spent €10.00 of €10.00 this month");
        });
    }

    @Test
    @DisplayName("One payment can reach several budgets, and skip a level")
    void whenOnePaymentReachesTwoBudgets_thenBothAreTold() {
        budget(dora, null, "15");
        budget(dora, TransactionCategory.GROCERIES, "10");
        budget(dora, TransactionCategory.TRAVEL, "1");

        buy(dora, cardOf(dora), Shop.CORNER_MARKET, "12");

        assertThat(toldTo(dora)).extracting(Notification::getTitle).containsExactlyInAnyOrder(
                "You have used 80% of your budget for everything", "Your budget for groceries is used up");
        assertThat(toldTo(dora)).extracting(Notification::getDetail).containsExactlyInAnyOrder(
                "€3.00 of €15.00 left this month", "You have spent €12.00 of €10.00 this month");
    }

    @Test
    @DisplayName("A budget that is close to its limit is not mentioned again because of money that went elsewhere")
    void whenAPaymentDoesNotCountForABudget_thenItsOwnerIsNotToldAgain() {
        budget(dora, null, "10");
        budget(dora, TransactionCategory.TRAVEL, "2");
        Card card = cardOf(dora);

        buy(dora, card, Shop.SKYLINE_TRAVEL, "1.80");
        buy(dora, card, Shop.CORNER_MARKET, "6.50");
        assertThat(toldTo(dora)).extracting(Notification::getTitle).containsExactly(
                "You have used 83% of your budget for everything", "You have used 90% of your budget for travel");

        Pocket pocket = pocketService.create(dora, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(dora)).build());
        pocketService.moveIn(dora, pocket.getId(), new BigDecimal("5"));

        assertThat(toldTo(dora)).hasSize(2);
    }

    @Test
    @DisplayName("Money that is only moved, and payments that fail, do not count for a budget")
    void whenNothingIsSpent_thenNoBudgetIsReached() {
        budget(dora, null, "10");

        send(dora, emil, "500", null);
        send(emil, dora, "9", null);

        assertThat(toldTo(dora)).extracting(Notification::getKind).containsExactly(NotificationKind.MONEY_RECEIVED);
    }

    @Test
    @DisplayName("What a shop takes by itself is news, unlike a payment that somebody makes. If it fails, so is that")
    void whenAShopChargesACardByItself_thenItsOwnerIsTold() {
        Card card = cardOf(dora);
        recurringService.pay(dora, card.getId(), Shop.MAGPIE_MUSIC, new BigDecimal("9.99"), Frequency.MONTHLY);
        assertThat(toldTo(dora)).isEmpty();

        recurringJob.run(LocalDate.now().plusMonths(1));
        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.SHOP_CHARGED);
            assertThat(notification.getTitle()).isEqualTo("Magpie Music has charged €9.99");
            assertThat(notification.getDetail()).isEqualTo("Your card Online has paid it, like every month.");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });

        blockedShopService.setBlocked(dora, Shop.MAGPIE_MUSIC, true);
        recurringJob.run(LocalDate.now().plusMonths(2));
        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.CARD_DECLINED);
            assertThat(notification.getTitle()).isEqualTo("Your card Online was declined");
            assertThat(notification.getDetail()).isEqualTo("€9.99 at Magpie Music. Shop is blocked.");
        });
    }

    @Test
    void whenAScheduledTransferIsMade_orFails_thenTheOneWhoPlannedItIsTold() {
        LocalDate day = LocalDate.now().plusDays(1);
        for (String amount : List.of("15", "6")) {
            scheduleService.create(dora, ScheduleRequest.builder().wallet(walletOf(dora)).username("emil2026")
                    .amount(new BigDecimal(amount)).frequency(Frequency.ONCE)
                    .firstDay(amount.equals("15") ? day : day.plusDays(1)).note("Rent").build());
        }

        job.run(day);
        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.SCHEDULE_PAID);
            assertThat(notification.getTitle()).isEqualTo("€15.00 went to emil2026 as scheduled");
            assertThat(notification.getDetail()).isEqualTo("“Rent”");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });
        assertThat(toldTo(emil)).extracting(Notification::getTitle).containsExactly("dora2026 sent you €15.00");

        job.run(day.plusDays(1));
        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.SCHEDULE_FAILED);
            assertThat(notification.getTitle()).isEqualTo("€6.00 to emil2026 could not be sent as scheduled");
            assertThat(notification.getDetail()).isEqualTo("Not enough funds");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });
        assertThat(toldTo(emil)).hasSize(1);
    }

    @Test
    @DisplayName("Money that is put aside regularly is mentioned if that fails, and when there is enough of it")
    void whenSavingRegularlyFails_orIsDone_thenTheOwnerIsTold() {
        LocalDate day = LocalDate.now().plusDays(1);
        UUID holiday = pocketService.create(dora, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(dora)).targetAmount(new BigDecimal("30")).build()).getId();
        savingService.setUp(dora, holiday, SavingRequest.builder()
                .amount(new BigDecimal("15")).frequency(Frequency.WEEKLY).firstDay(day).build());

        savingJob.run(day);
        assertThat(toldTo(dora)).isEmpty();

        savingJob.run(day.plusWeeks(1));
        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.SAVING_FAILED);
            assertThat(notification.getKind().isWarning()).isTrue();
            assertThat(notification.getTitle()).isEqualTo("€15.00 could not be put into Holiday");
            assertThat(notification.getDetail()).isEqualTo("Not enough funds");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });

        walletService.topUp(dora, walletOf(dora), new BigDecimal("10"));
        savingJob.run(day.plusWeeks(2));
        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.TARGET_REACHED);
            assertThat(notification.getKind().isWarning()).isFalse();
            assertThat(notification.getTitle()).isEqualTo("Holiday has reached its target");
            assertThat(notification.getDetail())
                    .isEqualTo("You have the €30.00 you wanted. Nothing more goes in by itself.");
            assertThat(notification.getLink()).isEqualTo("/pockets");
        });
    }

    @Test
    void whenAPocketIsClosedRightAfterItsTargetWasReached_thenThereIsNothingToTell() {
        UUID holiday = pocketService.create(dora, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(dora)).targetAmount(new BigDecimal("5")).build()).getId();
        savingService.setUp(dora, holiday, SavingRequest.builder()
                .amount(new BigDecimal("1")).frequency(Frequency.WEEKLY).firstDay(LocalDate.now().plusDays(1)).build());

        inTransaction.executeWithoutResult(transaction -> {
            pocketService.moveIn(dora, holiday, new BigDecimal("5"));
            pocketService.close(dora, holiday);
        });

        assertThat(toldTo(dora)).isEmpty();
    }

    /** Switches dora to Premium and returns the day that is paid for until then. €10.01 more than that are left. */
    private LocalDate switchToPremium() {
        walletService.topUp(dora, walletOf(dora), new BigDecimal("29.99"));
        subscriptionService.upgrade(dora, UpgradeRequest.builder()
                .period(SubscriptionPeriod.MONTHLY).walletId(walletOf(dora)).build(), SubscriptionType.PREMIUM);
        return SubscriptionPeriod.MONTHLY.after(LocalDate.now());
    }

    @Test
    @DisplayName("Before a plan is paid again its owner is told when, how much and from which wallet. Once is enough")
    void whenAPlanIsAboutToBeRenewed_thenItsOwnerIsTold_andAgainWhenItWas() {
        LocalDate day = switchToPremium();
        renewalJob.run(day.minusDays(4));
        assertThat(toldTo(dora)).isEmpty();

        renewalJob.run(day.minusDays(3));
        renewalJob.run(day.minusDays(3));
        renewalJob.run(day.minusDays(1));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.PLAN_DUE);
            assertThat(notification.getTitle()).isEqualTo("Your Premium plan renews on " + format.date(day));
            assertThat(notification.getDetail()).isEqualTo("€19.99 will be taken from Vault Zero.");
            assertThat(notification.getLink()).isEqualTo("/subscriptions");
        });

        renewalJob.run(day);

        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.PLAN_RENEWED);
            assertThat(notification.getTitle())
                    .isEqualTo("Your Premium plan goes on until " + format.date(day.plusMonths(1)));
            assertThat(notification.getDetail()).isEqualTo("€19.99 was paid for it.");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });
    }

    @Test
    @DisplayName("There is still time to add money or to unfreeze the wallet, so the notification says so")
    void whenAPlanCouldNotBePaid_thenItsOwnerIsToldInTime_andAgainWhenItHasEnded() {
        LocalDate day = switchToPremium();
        send(dora, emil, "20", null);

        renewalJob.run(day.minusDays(3));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> assertThat(notification.getDetail())
                .isEqualTo("€19.99 will be taken from Vault Zero. There is not enough in it yet."));

        walletService.setFrozen(dora, walletOf(dora), true);
        renewalJob.run(day);

        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.PLAN_UNPAID);
            assertThat(notification.getKind().isWarning()).isTrue();
            assertThat(notification.getTitle()).isEqualTo("Your Premium plan has ended");
            assertThat(notification.getDetail())
                    .isEqualTo("€19.99 could not be paid: Inactive wallet. You have the Standard plan now.");
            assertThat(notification.getLink()).isEqualTo("/subscriptions");
        });
    }

    @Test
    void whenTheMainWalletIsFrozen_thenTheNotificationSaysSo() {
        LocalDate day = switchToPremium();
        walletService.setFrozen(dora, walletOf(dora), true);

        renewalJob.run(day.minusDays(3));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> assertThat(notification.getDetail())
                .isEqualTo("€19.99 will be taken from Vault Zero. It is still frozen."));
    }

    @Test
    void whenAPlanIsNotToBeRenewed_thenItsOwnerIsToldBeforeItEnds_andWhenItHas() {
        LocalDate day = switchToPremium();
        renewalService.setRenewal(dora, false);

        renewalJob.run(day.minusDays(3));
        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.PLAN_DUE);
            assertThat(notification.getTitle()).isEqualTo("Your Premium plan ends on " + format.date(day));
            assertThat(notification.getDetail())
                    .isEqualTo("You have the Standard plan from then on. Turn on the renewal to keep Premium.");
        });

        renewalJob.run(day);
        assertThat(toldTo(dora)).hasSize(2).first().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.PLAN_ENDED);
            assertThat(notification.getKind().isWarning()).isFalse();
            assertThat(notification.getTitle()).isEqualTo("Your Premium plan has ended");
            assertThat(notification.getDetail()).isEqualTo("You have the Standard plan now.");
            assertThat(notification.getLink()).isEqualTo("/subscriptions");
        });
    }

    /** The rate of 1.0695 dollars is already beyond it. */
    private UUID reachedAlertOf(User user) {
        return alertRepository.save(RateAlert.builder()
                .owner(user).fromCurrency(Currency.getInstance("EUR")).toCurrency(Currency.getInstance("USD"))
                .target(new BigDecimal("1.05")).rising(true).createdOn(LocalDateTime.now()).build()).getId();
    }

    @Test
    @DisplayName("The job may run in two applications at the same moment")
    void whenTwoJobsFindTheSameRateAlert_thenItsOwnerIsToldOnce() throws Exception {
        UUID alert = reachedAlertOf(dora);
        assertThat(alertService.getReached()).contains(alert);

        Callable<Boolean> tell = () -> {
            alertService.tell(alert);
            return true;
        };
        assertThat(atOnce(List.of(tell, tell, tell, tell))).containsOnly(true);

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.RATE_REACHED);
            assertThat(notification.getKind().isWarning()).isFalse();
            assertThat(notification.getTitle()).isEqualTo("1 EUR is 1.0695 USD now");
            assertThat(notification.getDetail()).isEqualTo("You wanted to know when it rises to 1.05.");
            assertThat(notification.getLink()).isEqualTo("/exchange");
        });
        assertThat(alertService.getAll(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("Somebody who could not be told is told later: the alert stays until the notification is written")
    void whenTheNotificationOfARateFails_thenTheAlertStays() {
        UUID alert = reachedAlertOf(dora);

        jdbcTemplate.execute("alter table notification rename to notification_gone");
        try {
            assertThatThrownBy(() -> alertService.tell(alert)).isInstanceOf(DataAccessException.class);
        } finally {
            jdbcTemplate.execute("alter table notification_gone rename to notification");
        }
        assertThat(alertService.getReached()).contains(alert);

        alertService.tell(alert);
        assertThat(toldTo(dora)).hasSize(1);
    }

    /** The rate of 1.0695 dollars is good enough already. */
    private UUID reachedOrderOf(User user, String amount) {
        LocalDateTime now = LocalDateTime.now();
        Wallet dollars = walletRepository.save(Wallet.builder().owner(user).nickname("Dollars")
                .status(WalletStatus.ACTIVE).balance(BigDecimal.ZERO).currency(Currency.getInstance("USD"))
                .createdOn(now).updatedOn(now).build());

        return orderRepository.save(ExchangeOrder.builder().owner(user)
                .fromWallet(walletRepository.findById(walletOf(user)).orElseThrow()).toWallet(dollars)
                .amount(new BigDecimal(amount)).target(new BigDecimal("1.05")).createdOn(now).build()).getId();
    }

    @Test
    void whenAWaitingExchangeIsMade_thenItsOwnerIsTold() {
        orderService.carryOut(reachedOrderOf(dora, "10"));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.EXCHANGE_DONE);
            assertThat(notification.getKind().isWarning()).isFalse();
            assertThat(notification.getTitle()).isEqualTo("€10.00 was exchanged for $10.58");
            assertThat(notification.getDetail()).isEqualTo("The rate got to 1 EUR = 1.0695 USD.");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + transactionService
                    .getAllByUserId(dora.getId()).stream()
                    .filter(transaction -> transaction.getType() == TransactionType.WITHDRAWAL)
                    .findFirst().orElseThrow().getId());
        });
    }

    @Test
    void whenAWaitingExchangeIsNotPossible_thenItsOwnerIsToldWhy() {
        orderService.carryOut(reachedOrderOf(dora, "50"));

        assertThat(toldTo(dora)).singleElement().satisfies(notification -> {
            assertThat(notification.getKind()).isEqualTo(NotificationKind.EXCHANGE_FAILED);
            assertThat(notification.getKind().isWarning()).isTrue();
            assertThat(notification.getTitle()).isEqualTo("€50.00 could not be exchanged for USD");
            assertThat(notification.getDetail()).isEqualTo("Not enough funds. It is not tried again.");
            assertThat(notification.getLink()).isEqualTo("/transactions/" + latestOf(dora).getId());
        });
    }

    @Test
    void whenThePaymentIsTakenBack_thenNobodyIsTold() {
        inTransaction.executeWithoutResult(status -> {
            send(dora, emil, "5", null);
            status.setRollbackOnly();
        });

        assertThat(toldTo(emil)).isEmpty();
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("A notification that cannot be written changes nothing about the payment")
    void whenTheNotificationFails_thenThePaymentIsMade() {
        errors = 1;
        jdbcTemplate.execute("alter table notification rename to notification_gone");
        try {
            Transaction payment = send(dora, emil, "5", null);
            waitForNotifications();

            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
            assertThat(balanceOf(emil)).isEqualByComparingTo("25.00");
        } finally {
            jdbcTemplate.execute("alter table notification_gone rename to notification");
        }

        assertThat(toldTo(emil)).isEmpty();
        send(dora, emil, "1", null);
        assertThat(toldTo(emil)).hasSize(1);
    }

    @Test
    @DisplayName("A payment does not wait until its notification is written")
    void whenNotificationsAreSlow_thenThePaymentIsNot() {
        CountDownLatch busy = new CountDownLatch(1);
        for (int thread = 0; thread < taskExecutor.getCorePoolSize(); thread++) {
            taskExecutor.execute(() -> await(busy));
        }
        try {
            assertThat(send(dora, emil, "5", null).getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(balanceOf(emil)).isEqualByComparingTo("25.00");
            assertThat(notificationCentre.getLatest(emil.getId())).isEmpty();
        } finally {
            busy.countDown();
        }
        assertThat(toldTo(emil)).hasSize(1);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private PaymentRequest ask(User requester, User payer, String amount, String note) {
        return requestService.ask(requester, AskRequest.builder().username(payer.getUsername())
                .amount(new BigDecimal(amount)).wallet(walletOf(requester)).note(note).build());
    }

    private UUID budget(User user, TransactionCategory category, String amount) {
        return budgetService.create(user, BudgetRequest.builder()
                .category(category).amount(new BigDecimal(amount)).build()).getId();
    }
}
