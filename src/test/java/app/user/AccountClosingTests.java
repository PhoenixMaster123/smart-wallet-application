package app.user;

import app.CommittedChanges;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.DuePayment;
import app.card.model.Shop;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.exception.RejectedException;
import app.exchange.model.ExchangeOrder;
import app.exchange.repository.ExchangeOrderRepository;
import app.exchange.service.ExchangeOrderService;
import app.notification.model.Notification;
import app.notification.service.NotificationCentre;
import app.pocket.service.PocketService;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionStatus;
import app.user.model.User;
import app.user.service.AccountClosingService;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import app.web.dto.AskRequest;
import app.web.dto.CardRequest;
import app.web.dto.PocketRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Leaving while others are using the application. Everybody starts with €20.00. */
class AccountClosingTests extends CommittedChanges {

    private static final BigDecimal EVERYTHING = new BigDecimal("20.00");

    @Autowired
    private AccountClosingService closingService;

    @Autowired
    private CardService cardService;

    @Autowired
    private RecurringPaymentService recurringService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ExchangeOrderService orderService;

    @Autowired
    private ExchangeOrderRepository orderRepository;

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private User emil;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
    }

    private void spendEverything(User user) {
        walletService.withdrawal(user, walletOf(user), EVERYTHING, "Everything");
    }

    private boolean close(User user) {
        closingService.close(userService.getById(user.getId()), "123123");
        return true;
    }

    private boolean isClosed(User user) {
        return userService.getById(user.getId()).isClosed();
    }

    private TransferRequest fiveEurosForDora() {
        return TransferRequest.builder().walletId(walletOf(emil))
                .recipientUsername("dora2026").amount(new BigDecimal("5")).build();
    }

    @RepeatedTest(5)
    @DisplayName("Money that is on its way arrives before the account closes, or stays with the sender")
    void whenMoneyArrivesAtTheSameMoment_thenNoneIsLost() throws Exception {
        spendEverything(dora);

        atOnce(List.of(
                orNull(() -> close(dora)),
                orNull(() -> walletService.transfer(emil, fiveEurosForDora()))));

        assertThat(balanceOf(dora)).isEqualByComparingTo(isClosed(dora) ? "0.00" : "5.00");
        assertThat(balanceOf(emil).add(balanceOf(dora))).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("A transfer that has begun while the account was open finds its wallet shut")
    void whenTheAccountClosesDuringATransfer_thenTheMoneyStaysWithTheSender() {
        spendEverything(dora);

        transactions.executeWithoutResult(transfer -> {
            assertThat(walletRepository.findByOwnerUsername("dora2026")).singleElement()
                    .satisfies(wallet -> assertThat(wallet.getStatus()).isEqualTo(WalletStatus.ACTIVE));
            CompletableFuture.supplyAsync(() -> close(dora)).join();

            assertThatThrownBy(() -> walletService.transfer(emil, fiveEurosForDora()))
                    .isInstanceOf(RejectedException.class)
                    .hasMessage("dora2026 cannot receive money at the moment.");
            transfer.setRollbackOnly();
        });

        assertThat(isClosed(dora)).isTrue();
        assertThat(balanceOf(dora)).isZero();
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
    }

    @RepeatedTest(5)
    @DisplayName("Two administrators who leave at the same moment do not leave everybody else alone")
    void whenTheLastTwoAdministratorsLeaveAtOnce_thenOneStays() throws Exception {
        List<User> admins = List.of(dora, emil);
        admins.forEach(this::spendEverything);
        admins.forEach(admin -> userService.switchRole(admin.getId()));

        atOnce(admins.stream().map(admin -> orNull(() -> close(admin))).toList());

        assertThat(admins).filteredOn(this::isClosed).hasSize(1);
    }

    @RepeatedTest(5)
    @DisplayName("A card payment locks the card before the wallet, and so does this. Neither waits for the other")
    void whenACardPaysAtTheSameMoment_thenBothGetAnAnswer() throws Exception {
        Card card = cardService.create(dora, CardRequest.builder().name("Everyday").wallet(walletOf(dora))
                .colour(CardColour.IRIS).build());
        spendEverything(dora);

        List<Boolean> results = atOnce(List.of(
                () -> close(dora),
                orNull(() -> cardService.pay(dora, card.getId(), Shop.CORNER_MARKET, BigDecimal.ONE) != null)));

        assertThat(results.get(0)).isTrue();
        assertThat(isClosed(dora)).isTrue();
    }

    @RepeatedTest(5)
    @DisplayName("A shop that charges the card by itself at that moment gets an answer as well")
    void whenAShopChargesACardAtTheSameMoment_thenBothGetAnAnswer() throws Exception {
        Card card = cardService.create(dora, CardRequest.builder().name("Everyday").wallet(walletOf(dora))
                .colour(CardColour.IRIS).build());
        walletService.topUp(dora, walletOf(dora), BigDecimal.ONE);
        recurringService.pay(dora, card.getId(), Shop.MAGPIE_MUSIC, BigDecimal.ONE, Frequency.WEEKLY);
        spendEverything(dora);
        LocalDate next = LocalDate.now().plusWeeks(1);
        DuePayment due = recurringService.findDue(next).get(0);

        assertThat(atOnce(List.of(() -> close(dora), () -> {
            recurringService.payNext(due, next);
            return true;
        }))).containsOnly(true);

        assertThat(isClosed(dora)).isTrue();
        assertThat(recurringService.getAll(dora.getId())).isEmpty();
    }

    private Wallet openDollars(User user) {
        LocalDateTime now = LocalDateTime.now();
        return walletRepository.save(Wallet.builder().owner(user).nickname("Dollars")
                .status(WalletStatus.ACTIVE).balance(BigDecimal.ZERO).currency(Currency.getInstance("USD"))
                .createdOn(now).updatedOn(now).build());
    }

    /** An exchange whose rate is good enough by now. */
    private UUID waitFor(Wallet dollars) {
        User owner = dollars.getOwner();
        Wallet euros = walletRepository.findById(walletOf(owner)).orElseThrow();
        return orderRepository.save(ExchangeOrder.builder().owner(owner).fromWallet(euros).toWallet(dollars)
                .amount(BigDecimal.ONE).target(BigDecimal.ONE).createdOn(LocalDateTime.now()).build()).getId();
    }

    @Test
    @DisplayName("An exchange that is being made is finished first, and then the account closes")
    void whenTheAccountClosesDuringAnExchange_thenItWaitsForIt() throws Exception {
        UUID order = waitFor(openDollars(dora));
        waitFor(openDollars(emil));
        spendEverything(dora);

        CompletableFuture<Boolean> closing = transactions.execute(exchange -> {
            orderRepository.findWithLockById(order).orElseThrow();
            CompletableFuture<Boolean> later = CompletableFuture.supplyAsync(() -> close(dora));
            assertThatThrownBy(() -> later.get(400, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            orderService.carryOut(order);
            return later;
        });

        assertThat(closing.get(10, TimeUnit.SECONDS)).isTrue();
        assertThat(isClosed(dora)).isTrue();
        assertThat(orderService.getWaiting(dora.getId())).isEmpty();
        assertThat(orderService.getWaiting(emil.getId())).hasSize(1);
    }

    @Test
    @DisplayName("An exchange that was ordered while the account was closing does not stay behind")
    void whenAnExchangeIsOrderedAMomentBefore_thenItIsCancelledAsWell() {
        Wallet dollars = openDollars(dora);

        transactions.executeWithoutResult(closing -> {
            assertThat(orderService.getWaiting(dora.getId())).isEmpty();
            CompletableFuture.runAsync(() -> waitFor(dollars)).join();
            orderService.cancelAllOf(dora.getId());
        });

        assertThat(orderService.getWaiting(dora.getId())).isEmpty();
    }

    @RepeatedTest(5)
    @DisplayName("An exchange that has waited is locked before its wallets here as well")
    void whenAWaitingExchangeIsMadeAtTheSameMoment_thenBothGetAnAnswer() throws Exception {
        UUID order = waitFor(openDollars(dora));
        spendEverything(dora);

        assertThat(atOnce(List.of(() -> close(dora), () -> {
            orderService.carryOut(order);
            return true;
        }))).containsOnly(true);

        assertThat(isClosed(dora)).isTrue();
        assertThat(orderService.getWaiting(dora.getId())).isEmpty();
        assertThat(balanceOf(dora)).isZero();
    }

    @Test
    void whenSomebodyLeaves_thenThoseWhoWereWaitingAreTold() {
        requestService.ask(emil, AskRequest.builder().wallet(walletOf(emil)).username("dora2026")
                .amount(new BigDecimal("5")).build());
        scheduleService.create(emil, ScheduleRequest.builder().wallet(walletOf(emil)).username("dora2026")
                .amount(new BigDecimal("7")).frequency(Frequency.MONTHLY)
                .firstDay(LocalDate.now().plusDays(3)).build());
        spendEverything(dora);
        waitForNotifications();

        close(dora);
        waitForNotifications();

        assertThat(notificationCentre.getLatest(emil.getId())).extracting(Notification::getTitle)
                .containsExactlyInAnyOrder("dora2026 declined your request for €5.00",
                        "€7.00 to dora2026 is no longer scheduled");
        assertThat(notificationCentre.getLatest(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("If something was left to do after all, nothing has happened to anybody")
    void whenTheAccountCannotBeClosed_thenEverythingStays() throws Exception {
        cardService.create(dora, CardRequest.builder().name("Everyday").wallet(walletOf(dora))
                .colour(CardColour.IRIS).build());
        pocketService.create(dora, PocketRequest.builder().name("Holiday").wallet(walletOf(dora)).build());
        requestService.ask(emil, AskRequest.builder().wallet(walletOf(emil)).username("dora2026")
                .amount(new BigDecimal("5")).build());
        scheduleService.create(emil, ScheduleRequest.builder().wallet(walletOf(emil)).username("dora2026")
                .amount(new BigDecimal("7")).frequency(Frequency.MONTHLY)
                .firstDay(LocalDate.now().plusDays(3)).build());
        waitForNotifications();

        assertThat(orNull(() -> close(dora)).call()).isNull();
        waitForNotifications();

        assertThat(cardService.getAll(dora.getId())).hasSize(1);
        assertThat(pocketService.getAll(dora.getId())).hasSize(1);
        assertThat(userService.getById(dora.getId()).getSubscriptions()).extracting(Subscription::getStatus)
                .containsExactly(SubscriptionStatus.ACTIVE);
        assertThat(notificationCentre.getLatest(emil.getId())).isEmpty();
        assertThat(requestService.getOpen(emil.getId())).hasSize(1);
        assertThat(scheduleService.getComingUp(emil.getId())).hasSize(1);
    }
}
