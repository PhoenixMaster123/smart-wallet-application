package app.wallet;

import app.CommittedChanges;
import app.analytics.service.CategoryService;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.ExchangeRates;
import app.exchange.service.ExchangeService;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.service.NotificationCentre;
import app.pocket.service.PocketService;
import app.pocket.service.SharedPocketService;
import app.report.service.ReportService;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.AccountClosingService;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import app.wallet.service.SharedWalletService;
import app.web.dto.AskRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.ContributionRequest;
import app.web.dto.ExchangeOrderRequest;
import app.web.dto.ExchangeRequest;
import app.web.dto.PayRequest;
import app.web.dto.PocketRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.SharedWalletRequest;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Dora has opened Household for herself and Emil. Fay has nothing to do with it. Everybody has €20.00 of their own. */
public class SharedWalletTests extends CommittedChanges {

    private static final Currency EUR = ExchangeRates.EURO;

    private static final Currency USD = Currency.getInstance("USD");

    @Autowired
    private SharedWalletService sharedWalletService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private CardService cardService;

    @Autowired
    private RecurringPaymentService recurringService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ExchangeService exchangeService;

    @Autowired
    private ExchangeOrderService orderService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private SharedPocketService sharedPocketService;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private ReportService reportService;

    @Autowired
    private AccountClosingService closingService;

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private ExchangeRates exchangeRates;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private User emil;

    private User fay;

    private UUID household;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
        fay = register("fay_2026");
        household = open(dora, "Household", EUR, "emil2026").getId();
    }

    private Wallet open(User user, String name, Currency currency, String with) {
        return sharedWalletService.open(user, SharedWalletRequest.builder()
                .nickname(name).currency(currency).username(with).build());
    }

    private void join() {
        sharedWalletService.join(emil, household);
    }

    private Wallet shared() {
        return walletRepository.findById(household).orElseThrow();
    }

    private BigDecimal inHousehold() {
        return shared().getBalance();
    }

    private void topUp(User user, String amount) {
        walletService.topUp(user, household, new BigDecimal(amount));
    }

    private Wallet leave(User person) {
        return sharedWalletService.leave(person, household, inHousehold());
    }

    private User reload(User user) {
        return userService.getById(user.getId());
    }

    /** The newest first. */
    private List<Transaction> activityOf(User user) {
        return transactionService.getLatestByUserId(user.getId(), 50);
    }

    private Transaction send(User sender, UUID wallet, User receiver, String amount) {
        return walletService.transfer(sender, transfer(wallet, receiver, amount));
    }

    private static TransferRequest transfer(UUID wallet, User receiver, String amount) {
        return TransferRequest.builder().walletId(wallet).recipientUsername(receiver.getUsername())
                .amount(new BigDecimal(amount)).build();
    }

    private Transaction move(User user, UUID from, UUID to, String amount) {
        Wallet paid = walletRepository.findById(from).orElseThrow();
        Wallet received = walletRepository.findById(to).orElseThrow();
        BigDecimal quoted = exchangeService.quote(SubscriptionType.DEFAULT, new BigDecimal(amount),
                paid.getCurrency(), received.getCurrency()).received();

        return exchangeService.exchange(user, ExchangeRequest.builder()
                .from(from).to(to).amount(new BigDecimal(amount)).quoted(quoted).build());
    }

    private Card card(User user, UUID wallet, String name) {
        return cardService.create(user, CardRequest.builder()
                .name(name).wallet(wallet).colour(CardColour.INDIGO).build());
    }

    /** One euro for Fay, every week from tomorrow on. */
    private void schedule(User user, UUID wallet) {
        scheduleService.create(user, ScheduleRequest.builder().username("fay_2026").amount(BigDecimal.ONE)
                .wallet(wallet).frequency(Frequency.WEEKLY).firstDay(LocalDate.now().plusDays(1)).build());
    }

    private PaymentRequest ask(User requester, UUID into, User payer, String amount) {
        return requestService.ask(requester, AskRequest.builder()
                .username(payer.getUsername()).wallet(into).amount(new BigDecimal(amount)).note("Rent").build());
    }

    private PayRequest payFrom(UUID wallet) {
        return PayRequest.builder().wallet(wallet).ratesDate(exchangeRates.getDate()).build();
    }

    private List<Notification> newsOf(User user) {
        waitForNotifications();
        return notificationCentre.getLatest(user.getId());
    }

    private static void assertNotFound(ThrowingCallable request) {
        assertThatThrownBy(request).isInstanceOf(NotFoundException.class);
    }

    private static void assertRejected(ThrowingCallable request, String reason) {
        assertThatThrownBy(request).isInstanceOf(RejectedException.class).hasMessage(reason);
    }

    /* ------------------------------------------------------- who is in it */

    @Test
    @DisplayName("Whoever is invited can do nothing with the wallet before they have accepted")
    void whenSomebodyIsInvited_thenTheyHaveToJoinFirst() {
        assertThat(reload(emil).getWallets()).extracting(Wallet::getNickname).containsExactly("Vault Zero");
        assertNotFound(() -> topUp(emil, "5"));
        assertNotFound(() -> walletService.getOwn(emil, household));

        join();

        assertThat(reload(emil).getWallets()).extracting(Wallet::getNickname).containsExactly("Vault Zero", "Household");
        assertThat(reload(dora).getWallets()).extracting(Wallet::getNickname).containsExactly("Vault Zero", "Household");
        topUp(emil, "5");
        assertThat(inHousehold()).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("Both can add money, pay, rename and freeze it, and each can have cards for it")
    void whenTwoShareAWallet_thenBothCanUseIt() {
        join();
        for (User person : List.of(dora, emil)) {
            topUp(person, "30");
            assertThat(send(person, household, fay, "3").getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            Card card = card(person, household, "Groceries");
            assertThat(cardService.pay(person, card.getId(), Shop.CORNER_MARKET, new BigDecimal("4")).getStatus())
                    .isEqualTo(TransactionStatus.SUCCEEDED);
            walletService.rename(person, household, "Home of " + person.getUsername());
            assertThat(shared().getNickname()).isEqualTo("Home of " + person.getUsername());
            walletService.setFrozen(person, household, true);
            assertThat(send(person, household, fay, "1").getFailureReason()).isEqualTo("Inactive wallet");
            walletService.setFrozen(person, household, false);
        }

        assertThat(inHousehold()).isEqualByComparingTo("46.00");
        assertThat(balanceOf(dora)).isEqualByComparingTo("20.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
        assertThat(balanceOf(fay)).isEqualByComparingTo("26.00");
    }

    @Test
    @DisplayName("For everybody else there is no such wallet, whatever they try")
    void whenSomebodyElseTries_thenThereIsNoSuchWallet() {
        join();
        topUp(dora, "10");

        assertNotFound(() -> topUp(fay, "5"));
        assertNotFound(() -> walletService.rename(fay, household, "Mine"));
        assertNotFound(() -> walletService.setFrozen(fay, household, true));
        assertNotFound(() -> card(fay, household, "Mine"));
        assertNotFound(() -> move(fay, household, walletOf(fay), "5"));
        assertNotFound(() -> ask(fay, household, dora, "5"));
        assertNotFound(() -> sharedWalletService.leave(fay, household, new BigDecimal("10.00")));
        assertNotFound(() -> sharedWalletService.invite(fay, household, "fay_2026"));
        assertRejected(() -> sharedWalletService.join(fay, household), "This invitation is no longer open.");
        assertThat(send(fay, household, dora, "5").getFailureReason()).isEqualTo("Wallet not owned by user");

        assertThat(inHousehold()).isEqualByComparingTo("10.00");
        assertThat(activityOf(fay)).extracting(Transaction::getStatus).containsExactly(TransactionStatus.FAILED);
        assertThat(activityOf(fay)).extracting(Transaction::getBalanceLeft).singleElement()
                .satisfies(left -> assertThat(left).isZero());
    }

    @Test
    @DisplayName("An invitation can be declined or taken back, and then somebody else can be invited")
    void whenTheInvitationEnds_thenSomebodyElseCanBeInvited() {
        assertRejected(() -> sharedWalletService.invite(dora, household, "fay_2026"),
                "emil2026 is invited already. Take that back first.");
        assertRejected(() -> sharedWalletService.decline(fay, household), "This invitation is no longer open.");

        sharedWalletService.decline(emil, household);
        assertRejected(() -> sharedWalletService.join(emil, household), "This invitation is no longer open.");
        assertRejected(() -> sharedWalletService.withdraw(dora, household), "Nobody is invited.");

        sharedWalletService.invite(dora, household, "fay_2026");
        assertThat(sharedWalletService.withdraw(dora, household).getUsername()).isEqualTo("fay_2026");
        assertRejected(() -> sharedWalletService.join(fay, household), "This invitation is no longer open.");

        sharedWalletService.invite(dora, household, " emil2026 ");
        join();
        join();
        assertRejected(() -> sharedWalletService.invite(dora, household, "fay_2026"),
                "Only two people can share a wallet, and emil2026 is in it.");
        assertRejected(() -> sharedWalletService.withdraw(dora, household), "emil2026 is in it already.");
        assertThat(reload(fay).getWallets()).hasSize(1);
    }

    @Test
    @DisplayName("Everybody can have one wallet for two at most, whoever has opened it")
    void whenSomebodyHasOneAlready_thenTheyCannotHaveAnother() {
        assertRejected(() -> open(dora, "Garden", EUR, "fay_2026"),
                "You already have a wallet for two: Household. Close it before you open another one.");
        UUID garden = open(fay, "Garden", EUR, "emil2026").getId();
        sharedWalletService.join(emil, garden);

        assertRejected(this::join, "You already have a wallet for two: Garden. Leave it before you join another one.");
        assertRejected(() -> open(emil, "Boat", EUR, "dora2026"),
                "You already have a wallet for two: Garden. Leave it before you open another one.");
        assertThat(shared().getOther(dora.getId())).isEmpty();

        sharedWalletService.leave(emil, garden, new BigDecimal("0.00"));
        join();
        assertThat(shared().getOther(dora.getId())).get().extracting(User::getUsername).isEqualTo("emil2026");
    }

    @Test
    @DisplayName("Nobody shares a wallet with themselves, with nobody or with somebody who is not there")
    void whenTheNameIsWrong_thenNoWalletIsOpened() {
        assertRejected(() -> open(fay, "Garden", EUR, "fay_2026"),
                "This is your own username. Enter somebody else's.");
        assertRejected(() -> open(fay, "Garden", EUR, "nobody"), "Nobody here is called nobody. Check the spelling.");
        assertRejected(() -> open(fay, "Garden", Currency.getInstance("XAU"), "dora2026"), "Choose one from the list");

        assertThat(reload(fay).getWallets()).hasSize(1);
    }

    @Test
    @DisplayName("It does not count for the plan of anybody, and it is nobody's main wallet")
    void whenAWalletIsShared_thenItIsApartFromTheirOwn() {
        join();
        subscriptionService.upgrade(dora, UpgradeRequest.builder().period(SubscriptionPeriod.MONTHLY)
                .walletId(walletOf(dora)).build(), SubscriptionType.PREMIUM);

        // Premium includes two wallets
        assertThat(walletService.open(reload(dora), "Dollars", USD).getNickname()).isEqualTo("Dollars");
        assertThatThrownBy(() -> walletService.open(reload(dora), "Pounds", Currency.getInstance("GBP")))
                .isInstanceOf(RejectedException.class).hasMessageContaining("Your Premium plan includes 2 wallets");
        assertThatThrownBy(() -> walletService.open(reload(emil), "Pounds", Currency.getInstance("GBP")))
                .isInstanceOf(RejectedException.class).hasMessageContaining("Your Standard plan includes 1 wallet");

        assertNotFound(() -> walletService.makeMain(dora, household));
        assertNotFound(() -> walletService.makeMain(emil, household));
        assertThat(reload(dora).getMainWallet().getId()).isEqualTo(walletOf(dora));
        assertThat(reload(dora).getWallets()).extracting(Wallet::getNickname)
                .containsExactly("Vault Zero", "Dollars", "Household");
    }

    @Test
    @DisplayName("What is sent to one of them arrives in a wallet of their own, even if only this one has the currency")
    void whenMoneyIsSentToOneOfThem_thenItIsTheirs() {
        UUID trip = open(fay, "New York", USD, "emil2026").getId();
        sharedWalletService.join(emil, trip);
        subscriptionService.upgrade(dora, UpgradeRequest.builder().period(SubscriptionPeriod.MONTHLY)
                .walletId(walletOf(dora)).build(), SubscriptionType.PREMIUM);
        UUID dollars = walletService.open(reload(dora), "Dollars", USD).getId();
        walletService.topUp(dora, dollars, new BigDecimal("30"));

        send(dora, dollars, fay, "10");
        send(dora, dollars, emil, "10");

        assertThat(walletRepository.findById(trip)).get().extracting(Wallet::hasMoney).isEqualTo(false);
        assertThat(balanceOf(fay)).isGreaterThan(new BigDecimal("29"));
        assertThat(balanceOf(emil)).isGreaterThan(new BigDecimal("29"));
    }

    @Test
    void whenAWalletIsShared_thenItHasNoPockets() {
        assertRejected(() -> pocketService.create(dora, PocketRequest.builder()
                .name("Holiday").wallet(household).build()), "A pocket belongs to one person. Choose a wallet of your own.");
    }

    @Test
    @DisplayName("What somebody saves with others comes back to a wallet of their own, so it has to come from one")
    void whenSomebodySavesWithOthers_thenNotFromTheSharedWallet() {
        topUp(dora, "10");
        UUID holiday = pocketService.create(fay, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(fay)).build()).getId();
        sharedPocketService.invite(fay, holiday, "dora2026");
        sharedPocketService.join(dora, holiday);

        assertRejected(() -> sharedPocketService.add(dora, holiday, ContributionRequest.builder()
                        .amount(BigDecimal.ONE).wallet(household).build()),
                "What you save is yours alone. Choose a wallet of your own.");
        assertThat(shared().getBalance()).isEqualByComparingTo("10");
    }

    /* ------------------------------------------------- what they both see */

    @Test
    @DisplayName("Both have every payment in their activity, and see which of them has made it")
    void whenOneOfThemPays_thenBothKnow() {
        join();
        topUp(dora, "50");
        Card groceries = card(emil, household, "Groceries");
        cardService.pay(emil, groceries.getId(), Shop.CORNER_MARKET, new BigDecimal("12.50"));
        send(dora, household, fay, "7.50");

        assertThat(activityOf(dora)).extracting(Transaction::getCounterparty, Transaction::getCategory,
                        transaction -> transaction.getBalanceLeft().toPlainString(), Transaction::getMadeBy)
                .containsExactly(
                        tuple("fay_2026", TransactionCategory.TRANSFER, "30.00", null),
                        tuple("Corner Market", TransactionCategory.GROCERIES, "37.50", "emil2026"),
                        tuple(null, TransactionCategory.TOP_UP, "50.00", null));
        assertThat(activityOf(emil)).extracting(Transaction::getCounterparty, Transaction::getCategory,
                        transaction -> transaction.getBalanceLeft().toPlainString(), Transaction::getMadeBy)
                .containsExactly(
                        tuple("fay_2026", TransactionCategory.TRANSFER, "30.00", "dora2026"),
                        tuple("Corner Market", TransactionCategory.GROCERIES, "37.50", null),
                        tuple(null, TransactionCategory.TOP_UP, "50.00", "dora2026"));
        assertThat(activityOf(dora).get(1).getCard().name()).isEqualTo("Groceries");
        assertThat(activityOf(dora).get(1).getCreatedOn()).isEqualTo(activityOf(emil).get(1).getCreatedOn());
        assertThat(activityOf(fay)).hasSize(1);
    }

    @Test
    @DisplayName("Money that somebody moves in or out is theirs for them, and from or to that person for the other one")
    void whenMoneyIsMovedInAndOut_thenEachSeesItInTheirOwnWay() {
        join();
        walletService.rename(emil, walletOf(emil), "Secret savings");

        move(emil, walletOf(emil), household, "15");
        move(emil, household, walletOf(emil), "4");

        assertThat(balanceOf(emil)).isEqualByComparingTo("9.00");
        assertThat(inHousehold()).isEqualByComparingTo("11.00");
        assertThat(activityOf(emil)).hasSize(4).allSatisfy(transaction -> {
            assertThat(transaction.getCategory()).isEqualTo(TransactionCategory.OWN_WALLETS);
            assertThat(transaction.getMadeBy()).isNull();
        });
        assertThat(activityOf(dora)).extracting(Transaction::getType, Transaction::getCategory,
                        Transaction::getCounterparty, Transaction::getMadeBy)
                .containsExactly(
                        tuple(TransactionType.WITHDRAWAL, TransactionCategory.TRANSFER, "emil2026", "emil2026"),
                        tuple(TransactionType.DEPOSIT, TransactionCategory.TRANSFER, "emil2026", "emil2026"));
        assertThat(activityOf(dora)).noneMatch(transaction -> transaction.getDescription().contains("Secret"));
    }

    @Test
    @DisplayName("What somebody has paid for an exchange is their own business. What arrived is not")
    void whenMoneyIsExchanged_thenTheFeeIsNotShown() {
        UUID trip = open(fay, "New York", USD, "dora2026").getId();
        sharedWalletService.leave(dora, household, new BigDecimal("0.00"));
        sharedWalletService.join(dora, trip);

        move(dora, walletOf(dora), trip, "10");

        Transaction own = activityOf(dora).get(0);
        Transaction other = activityOf(fay).get(0);
        assertThat(own.getConversion().fee()).isPositive();
        assertThat(other.getConversion().fee()).isNull();
        assertThat(other.getConversion().amount()).isEqualByComparingTo("10.00");
        assertThat(other.getAmount()).isEqualByComparingTo(own.getAmount());
        assertThat(other.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
    }

    @Test
    @DisplayName("It counts for the budgets of both, and in the category that each of them has chosen")
    void whenOneOfThemPays_thenItCountsForBoth() {
        join();
        topUp(dora, "50");
        for (User person : List.of(dora, emil)) {
            budgetService.create(person, BudgetRequest.builder()
                    .category(TransactionCategory.GROCERIES).amount(new BigDecimal("20")).build());
        }

        UUID card = card(emil, household, "Groceries").getId();
        cardService.pay(emil, card, Shop.CORNER_MARKET, new BigDecimal("18"));

        for (User person : List.of(dora, emil)) {
            assertThat(budgetService.getProgress(person.getId())).singleElement()
                    .satisfies(budget -> assertThat(budget.spent()).isEqualByComparingTo("18.00"));
            assertThat(newsOf(person)).extracting(Notification::getTitle)
                    .contains("You have used 90% of your budget for groceries");
        }

        categoryService.changeAll(emil, activityOf(emil).get(0).getId(), TransactionCategory.RESTAURANTS);
        cardService.pay(emil, card, Shop.CORNER_MARKET, new BigDecimal("1"));

        assertThat(activityOf(emil).get(0).getChosenCategory()).isEqualTo(TransactionCategory.RESTAURANTS);
        assertThat(activityOf(dora).get(0).getChosenCategory()).isNull();
    }

    @Test
    @DisplayName("What was tried and turned down is only told to whoever has tried it")
    void whenAPaymentFails_thenTheOtherOneIsNotTold() {
        join();

        assertThat(send(emil, household, fay, "5").getStatus()).isEqualTo(TransactionStatus.FAILED);

        assertThat(activityOf(emil)).hasSize(1);
        assertThat(activityOf(dora)).isEmpty();
    }

    @Test
    @DisplayName("Nobody sees what was before they came, or what comes after they have left")
    void whenSomebodyComesOrLeaves_thenTheySeeOnlyWhatWasMeanwhile() {
        topUp(dora, "50");
        join();
        send(dora, household, fay, "5");
        leave(emil);
        send(dora, household, fay, "6");

        assertThat(activityOf(emil)).extracting(transaction -> transaction.getAmount().toPlainString())
                .containsExactly("5.00");
        assertThat(activityOf(dora)).hasSize(3);
    }

    @Test
    @DisplayName("For everybody it begins on the day they came, also when the one who has opened it is gone")
    void whenSomebodyJoins_thenItBeginsForThemThen() {
        join();
        LocalDateTime opened = shared().getCreatedOn();
        LocalDateTime joined = shared().getSince(emil.getId());

        assertThat(joined).isAfter(opened);
        assertThat(shared().getSince(dora.getId())).isEqualTo(opened);

        leave(dora);

        assertThat(shared().getSince(emil.getId())).isEqualTo(joined);
    }

    @Test
    @DisplayName("Money for one of them out of it, and money from one of them into it, is written down for both sides")
    void whenTheyPayEachOther_thenEverythingAddsUp() {
        join();
        topUp(dora, "30");

        send(dora, household, emil, "10");
        requestService.pay(emil, ask(dora, household, emil, "4").getId(), payFrom(walletOf(emil)));

        assertThat(inHousehold()).isEqualByComparingTo("24.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("26.00");
        assertThat(activityOf(emil)).extracting(Transaction::getType, Transaction::getCounterparty,
                        Transaction::getMadeBy).containsExactlyInAnyOrder(
                        tuple(TransactionType.DEPOSIT, null, "dora2026"),
                        tuple(TransactionType.WITHDRAWAL, "emil2026", "dora2026"),
                        tuple(TransactionType.DEPOSIT, "dora2026", null),
                        tuple(TransactionType.WITHDRAWAL, "dora2026", null),
                        tuple(TransactionType.DEPOSIT, "emil2026", "dora2026"));
    }

    @Test
    @DisplayName("A request cannot be paid from the wallet that it goes into")
    void whenTheMoneyWouldStayWhereItIs_thenNothingHappens() {
        join();
        topUp(dora, "30");
        UUID request = ask(dora, household, emil, "4").getId();

        assertRejected(() -> requestService.pay(emil, request, payFrom(household)),
                "The money goes into Household. Choose another wallet.");

        assertThat(inHousehold()).isEqualByComparingTo("30.00");
        assertThat(requestService.getOpen(emil.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Somebody else pays a request into it, and it arrives for whoever has asked")
    void whenARequestIsPaidIntoIt_thenItIsSaidWhoHasAsked() {
        join();

        requestService.pay(fay, ask(emil, household, fay, "9").getId(), payFrom(walletOf(fay)));

        assertThat(inHousehold()).isEqualByComparingTo("9.00");
        assertThat(activityOf(emil)).singleElement().satisfies(arrived -> {
            assertThat(arrived.getCounterparty()).isEqualTo("fay_2026");
            assertThat(arrived.getMadeBy()).isNull();
        });
        assertThat(activityOf(dora)).singleElement().satisfies(arrived -> {
            assertThat(arrived.getCounterparty()).isEqualTo("fay_2026");
            assertThat(arrived.getMadeBy()).isEqualTo("emil2026");
        });
        assertThat(activityOf(fay)).singleElement()
                .satisfies(sent -> assertThat(sent.getCounterparty()).isEqualTo("emil2026"));
    }

    @Test
    @DisplayName("In the reports for administrators, every payment counts once")
    void whenAPaymentIsWrittenDownTwice_thenItIsReportedOnce() {
        join();
        topUp(dora, "50");
        long before = reportService.create(LocalDate.now()).payments();
        BigDecimal paid = reportService.create(LocalDate.now()).paid();

        send(emil, household, fay, "8");

        assertThat(reportService.create(LocalDate.now()).payments()).isEqualTo(before + 1);
        assertThat(reportService.create(LocalDate.now()).paid()).isEqualByComparingTo(paid.add(new BigDecimal("8")));
    }

    /* ------------------------------------------------------------- leaving */

    @Test
    @DisplayName("The money stays with the other one. Whatever used the wallet for the one who leaves ends")
    void whenSomebodyLeaves_thenNothingOfTheirsIsLeftBehind() {
        join();
        topUp(dora, "40");
        for (User person : List.of(dora, emil)) {
            Card card = card(person, household, "Groceries");
            recurringService.pay(person, card.getId(), Shop.MAGPIE_MUSIC, new BigDecimal("2"), Frequency.MONTHLY);
            schedule(person, household);
            ask(person, household, fay, "3");
        }

        Wallet left = leave(dora);

        assertThat(left.getNickname()).isEqualTo("Household");
        assertThat(inHousehold()).isEqualByComparingTo("36.00");
        assertThat(cardService.getAll(dora.getId())).isEmpty();
        assertThat(recurringService.getAll(dora.getId())).isEmpty();
        assertThat(scheduleService.getComingUp(dora.getId())).isEmpty();
        assertThat(requestService.getOpen(dora.getId())).isEmpty();
        assertThat(cardService.getAll(emil.getId())).hasSize(1);
        assertThat(recurringService.getAll(emil.getId())).hasSize(1);
        assertThat(scheduleService.getComingUp(emil.getId())).hasSize(1);
        assertThat(requestService.getOpen(fay.getId())).extracting(RequestEntry::person).containsExactly("emil2026");
        assertThat(requestService.getAnswered(fay.getId())).extracting(RequestEntry::status)
                .containsExactly(PaymentRequestStatus.CANCELLED);

        assertThat(reload(dora).getWallets()).hasSize(1);
        assertNotFound(() -> topUp(dora, "5"));
        assertThat(send(emil, household, fay, "6").getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
        assertThat(activityOf(dora)).noneMatch(transaction -> transaction.getAmount().intValue() == 6);
        sharedWalletService.invite(emil, household, "fay_2026");
        sharedWalletService.join(fay, household);
        assertThat(reload(fay).getWallets()).hasSize(2);
    }

    @Test
    @DisplayName("Things of theirs that have nothing to do with the wallet go on")
    void whenSomebodyLeaves_thenTheRestStays() {
        join();
        Card own = card(emil, walletOf(emil), "Everyday");
        schedule(emil, walletOf(emil));
        ask(emil, walletOf(emil), fay, "3");

        leave(emil);

        assertThat(cardService.getAll(emil.getId())).extracting(Card::getId).containsExactly(own.getId());
        assertThat(scheduleService.getComingUp(emil.getId())).hasSize(1);
        assertThat(requestService.getOpen(emil.getId())).hasSize(1);
    }

    @Test
    @DisplayName("An exchange that waits for a better rate ends as well, in both directions")
    void whenSomebodyLeaves_thenTheirWaitingExchangesEnd() {
        UUID trip = open(fay, "New York", USD, "emil2026").getId();
        sharedWalletService.join(emil, trip);
        orderService.create(emil, order(walletOf(emil), trip, "2"));
        orderService.create(emil, order(trip, walletOf(emil), "5"));
        orderService.create(fay, order(walletOf(fay), trip, "2"));

        sharedWalletService.leave(emil, trip, new BigDecimal("0.00"));

        assertThat(orderService.getWaiting(emil.getId())).isEmpty();
        assertThat(orderService.getWaiting(fay.getId())).hasSize(1);
    }

    private static ExchangeOrderRequest order(UUID from, UUID to, String rate) {
        return ExchangeOrderRequest.builder().from(from).to(to).amount(BigDecimal.TEN).rate(new BigDecimal(rate)).build();
    }

    @Test
    @DisplayName("Whoever is alone in it can close it, but only when it is empty")
    void whenTheLastOneLeaves_thenTheWalletIsClosed() {
        UUID paid = ask(dora, household, fay, "5").getId();
        requestService.pay(fay, paid, payFrom(walletOf(fay)));

        assertRejected(() -> leave(dora), "There is still money in Household. Move it to another wallet first.");
        assertThat(requestService.getOpen(emil.getId())).isEmpty();
        move(dora, household, walletOf(dora), "5");
        leave(dora);

        assertThat(reload(dora).getWallets()).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("25.00");
        assertThat(shared().getOwner()).isNull();
        assertThat(shared().getStatus()).isEqualTo(WalletStatus.INACTIVE);
        assertRejected(this::join, "This invitation is no longer open.");
        assertNotFound(() -> topUp(dora, "5"));
        assertThat(requestService.getAnswered(fay.getId())).hasSize(1);
        open(dora, "Garden", EUR, "emil2026");
    }

    @Test
    @DisplayName("Nobody leaves more behind than the page has shown them")
    void whenTheBalanceHasChanged_thenTheyLookAtItAgain() {
        join();
        topUp(emil, "10");
        Card card = card(dora, household, "Groceries");

        assertRejected(() -> sharedWalletService.leave(dora, household, new BigDecimal("0.00")),
                "The balance of Household has changed. Look at it again before you leave.");
        assertRejected(() -> sharedWalletService.leave(dora, household, null),
                "The balance of Household has changed. Look at it again before you leave.");

        assertThat(reload(dora).getWallets()).hasSize(2);
        assertThat(cardService.getAll(dora.getId())).extracting(Card::getId).containsExactly(card.getId());
    }

    @Test
    void whenAWalletIsNotShared_thenItCannotBeLeft_andNobodyCanBeInvited() {
        assertNotFound(() -> sharedWalletService.leave(fay, walletOf(fay), new BigDecimal("20.00")));
        assertNotFound(() -> sharedWalletService.invite(fay, walletOf(fay), "emil2026"));
        assertNotFound(() -> sharedWalletService.withdraw(fay, walletOf(fay)));
    }

    /* --------------------------------------------------- closing an account */

    @Test
    @DisplayName("Whoever closes their account leaves the wallet to the other one, with everything in it")
    void whenAnAccountIsClosed_thenTheWalletStaysWithTheOther() {
        join();
        topUp(dora, "40");
        walletService.withdrawal(dora, walletOf(dora), new BigDecimal("20.00"), "Everything");
        assertThat(closingService.getLeftToDo(reload(dora)).isNothing()).isTrue();
        assertThat(closingService.getLeftToDo(reload(dora)).leftBehind()).extracting(Wallet::getNickname)
                .containsExactly("Household");

        closingService.close(dora, "123123");

        assertThat(reload(emil).getWallets()).extracting(Wallet::getNickname).containsExactly("Vault Zero", "Household");
        assertThat(inHousehold()).isEqualByComparingTo("40.00");
        assertThat(send(emil, household, fay, "15").getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("Money in a wallet for two that only they are in has to be moved first")
    void whenTheyAreAloneInIt_thenTheMoneyIsStillTheirs() {
        topUp(dora, "3");
        walletService.withdrawal(dora, walletOf(dora), new BigDecimal("20.00"), "Everything");

        assertThat(closingService.getLeftToDo(reload(dora)).wallets()).extracting(Wallet::getNickname)
                .containsExactly("Household");
        assertThat(closingService.getLeftToDo(reload(dora)).leftBehind()).isEmpty();
        assertThatThrownBy(() -> closingService.close(dora, "123123")).isInstanceOf(RejectedException.class);
        assertThat(shared().getInvited()).isNotNull();

        walletService.withdrawal(dora, household, new BigDecimal("3.00"), "Everything");
        closingService.close(dora, "123123");
        assertRejected(this::join, "This invitation is no longer open.");
    }

    @Test
    @DisplayName("Whoever closes their account does not join any more, and the other one is told")
    void whenSomebodyInvitedClosesTheirAccount_thenTheInvitationEnds() {
        walletService.withdrawal(emil, walletOf(emil), new BigDecimal("20.00"), "Everything");

        closingService.close(emil, "123123");

        assertThat(newsOf(dora)).extracting(Notification::getTitle)
                .containsExactly("emil2026 declined your invitation to Household");
        sharedWalletService.invite(dora, household, "fay_2026");
    }

    /* ----------------------------------------------------- at the same time */

    @RepeatedTest(3)
    @DisplayName("Both pay at the same moment, and the same money is not spent twice")
    void whenBothPayAtOnce_thenTheMoneyIsSpentOnce() throws Exception {
        join();
        topUp(dora, "10");

        List<Callable<Transaction>> payments = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            payments.add(() -> send(dora, household, fay, "4"));
            payments.add(() -> send(emil, household, fay, "4"));
        }
        List<Transaction> made = atOnce(payments);

        assertThat(made).filteredOn(payment -> payment.getStatus() == TransactionStatus.SUCCEEDED).hasSize(2);
        assertThat(inHousehold()).isEqualByComparingTo("2.00");
        assertThat(balanceOf(fay)).isEqualByComparingTo("28.00");
        for (User person : List.of(dora, emil)) {
            assertThat(activityOf(person)).filteredOn(entry -> entry.getStatus() == TransactionStatus.SUCCEEDED
                    && entry.getType() == TransactionType.WITHDRAWAL).hasSize(2);
        }
    }

    @RepeatedTest(3)
    @DisplayName("Money goes back and forth between all of their wallets at the same moment, and not a cent is missing")
    void whenBothMoveMoneyAtOnce_thenTheSumStays() throws Exception {
        join();
        topUp(dora, "20");

        List<Callable<Object>> moves = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            moves.add(orNull(() -> move(dora, walletOf(dora), household, "1.10")));
            moves.add(orNull(() -> move(emil, household, walletOf(emil), "0.70")));
            moves.add(orNull(() -> send(dora, household, emil, "0.30")));
            moves.add(orNull(() -> send(emil, walletOf(emil), dora, "0.20")));
        }
        assertThat(atOnce(moves)).doesNotContainNull();

        assertThat(balanceOf(dora).add(balanceOf(emil)).add(inHousehold())).isEqualByComparingTo("60.00");
        assertThat(inHousehold()).isEqualByComparingTo("20.30");
    }

    @Test
    @DisplayName("A payment that waits while its sender leaves the wallet does not get any of the money")
    void whenSomebodyLeavesMeanwhile_thenTheirPaymentFails() throws Exception {
        join();
        topUp(dora, "10");

        List<CompletableFuture<Object>> waiting = transactions.execute(status -> {
            sharedWalletService.leave(emil, household, new BigDecimal("10.00"));
            List<CompletableFuture<Object>> late = List.of(
                    later(() -> send(emil, household, fay, "5").getFailureReason()),
                    later(() -> move(emil, household, walletOf(emil), "5")),
                    later(() -> walletService.topUp(emil, household, BigDecimal.ONE)),
                    later(() -> walletService.rename(emil, household, "Mine")));
            // They have to wait for this transaction
            late.forEach(payment -> assertThatThrownBy(() -> payment.get(100, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class));
            return late;
        });

        assertThat(waiting.get(0).get()).isEqualTo("Wallet not owned by user");
        for (CompletableFuture<Object> refused : waiting.subList(1, 4)) {
            assertThat(refused.get()).isEqualTo("Wallet by id " + household + " not found");
        }
        assertThat(inHousehold()).isEqualByComparingTo("10.00");
        assertThat(shared().getNickname()).isEqualTo("Household");
    }

    @Test
    @DisplayName("What somebody starts at the moment they leave ends as well")
    void whenSomethingIsStartedWhileTheyLeave_thenItEndsAsWell() throws Exception {
        join();

        CompletableFuture<Object> leaving = transactions.execute(status -> {
            card(emil, household, "Groceries");
            schedule(emil, household);
            ask(emil, household, fay, "3");
            // It begins before anybody else can see these, and has to wait for the wallet
            CompletableFuture<Object> late = later(() -> leave(emil));
            assertThatThrownBy(() -> late.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            return late;
        });

        assertThat(leaving.get()).isInstanceOf(Wallet.class);
        assertThat(cardService.getAll(emil.getId())).isEmpty();
        assertThat(scheduleService.getComingUp(emil.getId())).isEmpty();
        assertThat(requestService.getOpen(emil.getId())).isEmpty();
    }

    /** What comes out, or what the problem was. */
    private static CompletableFuture<Object> later(Callable<Object> request) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return request.call();
            } catch (Exception e) {
                return e.getMessage();
            }
        });
    }

    @RepeatedTest(3)
    @DisplayName("If both leave at the same moment, one of them stays, so the money does not end up with nobody")
    void whenBothLeaveAtOnce_thenOneOfThemStays() throws Exception {
        join();
        topUp(dora, "10");

        List<Object> left = atOnce(List.of(
                orNull(() -> sharedWalletService.leave(dora, household, new BigDecimal("10.00"))),
                orNull(() -> sharedWalletService.leave(emil, household, new BigDecimal("10.00")))));

        assertThat(left).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(shared().getOwner()).isNotNull();
        assertThat(inHousehold()).isEqualByComparingTo("10.00");
    }

    @RepeatedTest(3)
    @DisplayName("A form that is sent twice at once opens one wallet")
    void whenItIsOpenedTwiceAtOnce_thenThereIsOne() throws Exception {
        atOnce(List.of(orNull(() -> open(fay, "Garden", EUR, "emil2026")),
                orNull(() -> open(fay, "Garden", EUR, "emil2026")), orNull(() -> open(fay, "Garden", EUR, "emil2026"))));

        assertThat(reload(fay).getWallets()).hasSize(2);
    }

    @RepeatedTest(3)
    @DisplayName("Whoever joins while the wallet is closed is in it, or is told that it is gone")
    void whenSomebodyJoinsAndTheOtherLeavesAtOnce_thenNobodyIsLost() throws Exception {
        List<Object> done = atOnce(List.of(
                orNull(() -> sharedWalletService.join(emil, household)),
                orNull(() -> sharedWalletService.leave(dora, household, new BigDecimal("0.00")))));

        assertThat(done.get(1)).isNotNull();
        assertThat(reload(dora).getWallets()).hasSize(1);
        assertThat(reload(emil).getWallets()).hasSize(done.get(0) == null ? 1 : 2);
        if (done.get(0) != null) {
            topUp(emil, "5");
            assertThat(inHousehold()).isEqualByComparingTo("5.00");
        }
    }

    /* ---------------------------------------------------------------- news */

    @Test
    @DisplayName("Invitations, answers and goodbyes are news for the other one")
    void whenSomebodyIsInvited_orAnswers_orLeaves_thenTheOtherKnows() {
        assertThat(newsOf(emil)).singleElement().satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.WALLET_INVITATION);
            assertThat(news.getTitle()).isEqualTo("dora2026 invites you to share Household");
            assertThat(news.getDetail()).isEqualTo(
                    "Both of you can use the money in it. Join, or decline the invitation.");
            assertThat(news.getLink()).isEqualTo("/wallets#" + household);
            assertThat(news.getReadOn()).isNull();
        });

        join();
        assertThat(newsOf(emil)).singleElement().satisfies(news -> assertThat(news.getReadOn()).isNotNull());
        assertThat(newsOf(dora)).extracting(Notification::getKind, Notification::getTitle)
                .containsExactly(tuple(NotificationKind.WALLET_JOINED, "emil2026 shares Household with you now"));

        leave(dora);
        assertThat(newsOf(emil).get(0)).satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.WALLET_LEFT);
            assertThat(news.getTitle()).isEqualTo("dora2026 has left Household");
            assertThat(news.getDetail()).isEqualTo("What is in it is yours now. You can invite somebody else.");
        });

        sharedWalletService.invite(emil, household, "fay_2026");
        sharedWalletService.decline(fay, household);
        assertThat(newsOf(emil).get(0)).satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.WALLET_DECLINED);
            assertThat(news.getTitle()).isEqualTo("fay_2026 declined your invitation to Household");
        });

        sharedWalletService.invite(emil, household, "fay_2026");
        waitForNotifications();
        sharedWalletService.withdraw(emil, household);
        assertThat(newsOf(fay)).hasSize(2).allSatisfy(news -> assertThat(news.getReadOn()).isNotNull());
        assertThat(newsOf(emil)).extracting(Notification::getKind)
                .containsExactly(NotificationKind.WALLET_DECLINED, NotificationKind.WALLET_LEFT,
                        NotificationKind.WALLET_INVITATION);
    }

    @Test
    @DisplayName("Each hears of what the other one does with the money, and not of what they do themselves")
    void whenTheMoneyIsUsed_thenTheOtherOneIsTold() {
        join();
        topUp(emil, "60");
        cardService.pay(emil, card(emil, household, "Groceries").getId(), Shop.CORNER_MARKET, new BigDecimal("12.50"));
        send(emil, household, fay, "3");
        move(emil, walletOf(emil), household, "2");
        move(emil, household, walletOf(emil), "1");
        subscriptionService.upgrade(emil, UpgradeRequest.builder().period(SubscriptionPeriod.MONTHLY)
                .walletId(household).build(), SubscriptionType.PREMIUM);
        requestService.pay(fay, ask(emil, household, fay, "9").getId(), payFrom(walletOf(fay)));

        String plan = SubscriptionType.PREMIUM.priceFor(SubscriptionPeriod.MONTHLY).toPlainString();
        assertThat(newsOf(dora)).filteredOn(news -> news.getKind() == NotificationKind.WALLET_USED)
                .extracting(Notification::getTitle, Notification::getDetail)
                .containsExactlyInAnyOrder(
                        tuple("emil2026 added €60.00 to Household", null),
                        tuple("emil2026 paid €12.50 at Corner Market", "From Household."),
                        tuple("emil2026 sent €3.00 to fay_2026", "From Household."),
                        tuple("emil2026 added €2.00 to Household", null),
                        tuple("emil2026 took €1.00 out of Household", null),
                        tuple("emil2026 paid €" + plan + " for a plan", "From Household."),
                        tuple("fay_2026 sent €9.00 to Household", "“Rent”"));
        assertThat(newsOf(dora)).filteredOn(news -> news.getKind() == NotificationKind.WALLET_USED)
                .allSatisfy(news -> assertThat(news.getLink()).startsWith("/transactions/"));
        assertThat(newsOf(emil)).extracting(Notification::getKind)
                .doesNotContain(NotificationKind.WALLET_USED).contains(NotificationKind.MONEY_RECEIVED);
    }

    @Test
    @DisplayName("Whoever gets money out of it, or pays something into it, hears of that once")
    void whenTheOtherOneIsPartOfIt_thenTheyAreToldOnce() {
        join();
        topUp(dora, "30");
        waitForNotifications();
        notificationCentre.markAllAsRead(emil.getId());

        send(dora, household, emil, "10");
        requestService.pay(emil, ask(dora, household, emil, "4").getId(), payFrom(walletOf(emil)));

        assertThat(newsOf(emil)).filteredOn(news -> news.getReadOn() == null).extracting(Notification::getTitle)
                .containsExactly("dora2026 sent you €10.00");
    }
}
