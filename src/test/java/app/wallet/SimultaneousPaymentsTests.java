package app.wallet;

import app.CommittedChanges;
import app.budget.model.Budget;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.CardService;
import app.exchange.model.ExchangeOrder;
import app.exchange.repository.ExchangeOrderRepository;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.ExchangeService;
import app.pocket.model.Pocket;
import app.pocket.model.SharedPocket;
import app.pocket.service.PocketService;
import app.request.model.PaymentRequestStatus;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.AskRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.ExchangeOrderRequest;
import app.web.dto.ExchangeRequest;
import app.web.dto.PayRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Currency;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Payments that arrive at the same moment. */
public class SimultaneousPaymentsTests extends CommittedChanges {

    private static final Currency EUR = Currency.getInstance("EUR");

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private ExchangeService exchangeService;

    @Autowired
    private ExchangeOrderService orderService;

    @Autowired
    private ExchangeOrderRepository orderRepository;

    @Autowired
    private CardService cardService;

    @Autowired
    private BlockedShopService blockedShopService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private User emil;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
    }

    private Callable<Transaction> payment(User from, User to, String amount) {
        return () -> walletService.transfer(from, TransferRequest.builder()
                .walletId(walletOf(from)).recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
    }

    @Test
    @DisplayName("Eight payments of 5.00 from a balance of 20.00: four succeed, and no money appears or disappears")
    void whenPaymentsFromOneWalletArriveTogether_thenTheMoneyIsSpentOnce() throws Exception {
        List<Callable<Transaction>> payments = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            payments.add(payment(dora, emil, "5.00"));
        }

        List<Transaction> results = atOnce(payments);

        assertThat(results).filteredOn(result -> result.getStatus() == TransactionStatus.SUCCEEDED).hasSize(4);
        assertThat(balanceOf(dora)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Two people paying each other at the same moment do not block each other")
    void whenPaymentsCross_thenBothGoThrough() throws Exception {
        List<Callable<Transaction>> payments = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            payments.add(payment(dora, emil, "1.00"));
            payments.add(payment(emil, dora, "2.00"));
        }

        List<Transaction> results = atOnce(payments);

        assertThat(results).allMatch(result -> result.getStatus() == TransactionStatus.SUCCEEDED);
        assertThat(balanceOf(dora)).isEqualByComparingTo("25.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("Switching to a plan four times at once charges for it once")
    void whenPlanSwitchesArriveTogether_thenOnlyOneIsActive() throws Exception {
        walletService.topUp(dora, walletOf(dora), new BigDecimal("100.00"));

        List<Transaction> results = atOnce(Collections.nCopies(4, orNull(() -> switchToPremium(dora))));

        assertThat(results).filteredOn(Objects::nonNull).isNotEmpty();
        assertThat(jdbcTemplate.queryForObject("select count(*) from subscription where status = 'ACTIVE'"
                + " and owner_id in (select id from users where username = 'dora2026')", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Four requests for the last wallet of the plan open one")
    void whenWalletsAreOpenedTogether_thenThePlanIsNotExceeded() throws Exception {
        switchToPremium(dora);
        User onPremium = userService.getById(dora.getId());

        List<Wallet> opened = atOnce(Collections.nCopies(4, orNull(() -> walletService.open(onPremium, "Holiday", EUR))));

        assertThat(opened).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(walletRepository.findByOwnerUsername("dora2026")).hasSize(2);
    }

    @Test
    @DisplayName("Four exchanges of everything there is: one goes through")
    void whenExchangesArriveTogether_thenTheMoneyIsExchangedOnce() throws Exception {
        Wallet dollars = openDollars();

        List<Transaction> results = atOnce(Collections.nCopies(4, orNull(
                () -> exchange(walletOf(dora), dollars.getId(), "20.00", "21.28"))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(walletOf(dora))).isEqualByComparingTo("0.00");
        assertThat(balanceOf(dollars.getId())).isEqualByComparingTo("21.28");
    }

    @Test
    @DisplayName("Exchanges in both directions at the same moment do not block each other")
    void whenExchangesCross_thenAllGoThrough() throws Exception {
        Wallet dollars = openDollars();
        walletService.topUp(dora, dollars.getId(), new BigDecimal("20.00"));

        List<Callable<Transaction>> exchanges = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            // One cent of fee each
            exchanges.add(() -> exchange(walletOf(dora), dollars.getId(), "2.00", "2.12"));
            exchanges.add(() -> exchange(dollars.getId(), walletOf(dora), "2.00", "1.86"));
        }

        assertThat(atOnce(exchanges)).hasSize(8);
        assertThat(balanceOf(walletOf(dora))).isEqualByComparingTo("19.44");
        assertThat(balanceOf(dollars.getId())).isEqualByComparingTo("20.48");
    }

    /** The rate of 1.0695 dollars is good enough already. */
    private UUID reachedOrder(Wallet dollars) {
        return orderRepository.save(ExchangeOrder.builder().owner(dora)
                .fromWallet(walletRepository.findById(walletOf(dora)).orElseThrow()).toWallet(dollars)
                .amount(new BigDecimal("5.00")).target(new BigDecimal("1.05")).createdOn(LocalDateTime.now())
                .build()).getId();
    }

    private Callable<Boolean> carryOut(UUID order) {
        return () -> {
            orderService.carryOut(order);
            return true;
        };
    }

    @Test
    @DisplayName("Two applications can find the same waiting exchange at the same moment. It is made once")
    void whenAWaitingExchangeIsMadeTogether_thenTheMoneyIsExchangedOnce() throws Exception {
        Wallet dollars = openDollars();
        UUID order = reachedOrder(dollars);
        assertThat(orderService.getReached()).contains(order);

        assertThat(atOnce(Collections.nCopies(4, carryOut(order)))).containsOnly(true);

        assertThat(balanceOf(walletOf(dora))).isEqualByComparingTo("15.00");
        assertThat(balanceOf(dollars.getId())).isEqualByComparingTo("5.31");
        assertThat(orderService.getReached()).doesNotContain(order);
    }

    @RepeatedTest(3)
    @DisplayName("One that is cancelled at the very moment the rate is there is either made or cancelled")
    void whenAWaitingExchangeIsMadeAndCancelledTogether_thenOnlyOneOfThemHappens() throws Exception {
        Wallet dollars = openDollars();
        UUID order = reachedOrder(dollars);

        boolean cancelled = atOnce(List.of(carryOut(order), orNull(() -> orderService.cancel(dora, order) != null)))
                .get(1) != null;

        assertThat(balanceOf(walletOf(dora))).isEqualByComparingTo(cancelled ? "20.00" : "15.00");
        assertThat(balanceOf(dollars.getId())).isEqualByComparingTo(cancelled ? "0.00" : "5.31");
        assertThat(orderService.getWaiting(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("A form that arrives four times at once lets one exchange wait")
    void whenTheSameExchangeIsToWaitTogether_thenItWaitsOnce() throws Exception {
        Wallet dollars = openDollars();
        ExchangeOrderRequest form = ExchangeOrderRequest.builder().from(walletOf(dora)).to(dollars.getId())
                .amount(new BigDecimal("5.00")).rate(new BigDecimal("1.2")).build();
        User user = userService.getById(dora.getId());

        assertThat(atOnce(Collections.nCopies(4, orNull(() -> orderService.create(user, form)))))
                .filteredOn(Objects::nonNull).hasSize(1);

        assertThat(orderService.getWaiting(dora.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Four payments with a single-use card: one goes through")
    void whenASingleUseCardPaysTogether_thenItPaysOnce() throws Exception {
        Card card = createCard("Online shop", true);

        List<Transaction> results = atOnce(Collections.nCopies(4, () -> pay(card, "5.00")));

        assertThat(results).filteredOn(result -> result.getStatus() == TransactionStatus.SUCCEEDED).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("Six payments of 3.00 with a limit of 10.00: three go through")
    void whenPaymentsWithOneCardArriveTogether_thenTheLimitHolds() throws Exception {
        Card card = createCard("Everyday", false);
        cardService.setLimit(dora, card.getId(), new BigDecimal("10.00"));

        List<Transaction> results = atOnce(Collections.nCopies(6, () -> pay(card, "3.00")));

        assertThat(results).filteredOn(result -> result.getStatus() == TransactionStatus.SUCCEEDED).hasSize(3);
        assertThat(balanceOf(dora)).isEqualByComparingTo("11.00");
    }

    @RepeatedTest(5)
    @DisplayName("Once a shop is blocked, no payment that was on its way gets through anymore")
    void whenAShopIsBlockedWhileACardPays_thenNothingIsPaidAfterwards() throws Exception {
        Card card = createCard("Everyday", false);
        List<Callable<BigDecimal>> actions = new ArrayList<>(Collections.nCopies(6,
                () -> pay(card, "1.00").getAmount()));
        actions.add(3, () -> {
            blockedShopService.setBlocked(dora, Shop.CORNER_MARKET, true);
            return balanceOf(dora);
        });

        BigDecimal whenItWasBlocked = atOnce(actions).get(3);

        assertThat(balanceOf(dora)).isEqualByComparingTo(whenItWasBlocked);
    }

    @RepeatedTest(3)
    @DisplayName("Pressed four times at once, with no card left to lock: the shop is blocked once")
    void whenAShopIsBlockedTogether_thenItIsBlockedOnce() throws Exception {
        assertThat(atOnce(Collections.nCopies(4, () -> {
            blockedShopService.setBlocked(dora, Shop.CORNER_MARKET, true);
            return true;
        }))).containsOnly(true);

        assertThat(blockedShopService.getAll(dora.getId())).containsExactly(Shop.CORNER_MARKET);
        assertThat(jdbcTemplate.queryForObject("select count(*) from blocked_shop", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Four requests for the only card of the plan create one")
    void whenCardsAreCreatedTogether_thenThePlanIsNotExceeded() throws Exception {
        List<Card> created = atOnce(Collections.nCopies(4, orNull(() -> createCard("Everyday", false))));

        assertThat(created).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(cardService.getAll(dora.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Four times 8.00 into a pocket from a wallet with 20.00: two go through")
    void whenMoneyIsPutAsideTogether_thenThereIsOnlyWhatWasThere() throws Exception {
        Pocket pocket = createPocket();

        List<Pocket> results = atOnce(Collections.nCopies(4,
                orNull(() -> pocketService.moveIn(dora, pocket.getId(), new BigDecimal("8.00")))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("4.00");
        assertThat(inPockets()).isEqualByComparingTo("16.00");
    }

    @Test
    @DisplayName("8.00 into each of four pockets of a wallet with 20.00: two go through")
    void whenSeveralPocketsAreFilledTogether_thenTheWalletPaysForEachOfThem() throws Exception {
        List<Callable<Pocket>> moves = Stream.generate(this::createPocket).limit(4)
                .map(pocket -> orNull(() -> pocketService.moveIn(dora, pocket.getId(), new BigDecimal("8.00"))))
                .toList();

        List<Pocket> results = atOnce(moves);

        assertThat(results).filteredOn(Objects::nonNull).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("4.00");
        assertThat(inPockets()).isEqualByComparingTo("16.00");
    }

    @Test
    @DisplayName("Four times 8.00 out of a pocket with 20.00: two go through")
    void whenMoneyIsTakenOutTogether_thenThereIsOnlyWhatWasThere() throws Exception {
        Pocket pocket = createPocket();
        pocketService.moveIn(dora, pocket.getId(), new BigDecimal("20.00"));

        List<Pocket> results = atOnce(Collections.nCopies(4,
                orNull(() -> pocketService.takeOut(dora, pocket.getId(), new BigDecimal("8.00")))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("16.00");
        assertThat(inPockets()).isEqualByComparingTo("4.00");
    }

    @Test
    @DisplayName("Two wallets of one person are locked in the order of the database, whoever locks them")
    void whenTwoWalletsAreLocked_thenNobodyWaitsForTheOther() throws Exception {
        List<UUID> wallets = twoWalletsThatJavaWouldSortTheOtherWay();

        CompletableFuture<Object> both = transactions.execute(status -> {
            walletService.lockOwn(emil, wallets.get(0));
            CompletableFuture<Object> other = CompletableFuture.supplyAsync(() -> transactions.execute(inner ->
                    walletService.lockOwn(emil, wallets.get(1), wallets.get(0))));
            assertThatThrownBy(() -> other.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            // The other one waits for the first and must not have the second already
            walletService.lockOwn(emil, wallets.get(1));
            return other;
        });

        assertThat(both.get(10, TimeUnit.SECONDS)).isNotNull();
    }

    /** UUID.compareTo() takes half of them for negative numbers. The database compares their bytes. */
    private List<UUID> twoWalletsThatJavaWouldSortTheOtherWay() {
        for (int i = 0; i < 40; i++) {
            emil = register("sorted_" + i);
            switchToPremium(emil);
            emil = userService.getById(emil.getId());
            walletService.open(emil, "Second", Currency.getInstance("EUR"));
            List<UUID> sorted = userService.getById(emil.getId()).getWallets().stream().map(Wallet::getId)
                    .sorted(Comparator.comparing(UUID::toString)).toList();
            if (sorted.get(0).compareTo(sorted.get(1)) > 0) {
                return sorted;
            }
        }
        throw new IllegalStateException("Forty times the same order");
    }

    @Test
    @DisplayName("Closing a pocket four times at once returns its money once")
    void whenAPocketIsClosedTogether_thenItsMoneyReturnsOnce() throws Exception {
        Pocket pocket = createPocket();
        pocketService.moveIn(dora, pocket.getId(), new BigDecimal("15.00"));

        List<SharedPocket> results = atOnce(Collections.nCopies(4,
                orNull(() -> pocketService.close(dora, pocket.getId()))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("20.00");
        assertThat(pocketService.getAll(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("Eight payments of 2.50 that are rounded up to 3.00, from a wallet with 20.00: six go through")
    void whenPaymentsAreRoundedUpTogether_thenPriceAndChangeStayTogether() throws Exception {
        walletService.topUp(dora, walletOf(dora), new BigDecimal("19.99"));
        switchToPremium(dora);
        dora = userService.getById(dora.getId());
        List<Card> cards = List.of(createCard("Everyday", false), createCard("Travel", false));
        Pocket pocket = createPocket();
        pocketService.setRoundUps(dora, pocket.getId(), true);

        List<Callable<Transaction>> payments = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Card card = cards.get(i % 2);
            payments.add(() -> pay(card, "2.50"));
        }
        List<Transaction> results = atOnce(payments);

        assertThat(results).filteredOn(result -> result.getStatus() == TransactionStatus.SUCCEEDED).hasSize(6);
        assertThat(balanceOf(dora)).isEqualByComparingTo("2.00");
        assertThat(inPockets()).isEqualByComparingTo("3.00");
    }

    @Test
    @DisplayName("A pocket that is closed while cards pay: no payment fails, and no cent is lost")
    void whenThePocketIsClosedWhileCardsPay_thenEveryCentIsStillThere() throws Exception {
        Card card = createCard("Everyday", false);
        Pocket pocket = createPocket();
        pocketService.setRoundUps(dora, pocket.getId(), true);
        pocketService.moveIn(dora, pocket.getId(), new BigDecimal("5.00"));

        List<Callable<Object>> actions = new ArrayList<>(Collections.nCopies(6, () -> pay(card, "1.30")));
        actions.add(3, () -> pocketService.close(dora, pocket.getId()));
        List<Object> results = atOnce(actions);

        assertThat(results).filteredOn(Transaction.class::isInstance).hasSize(6)
                .allMatch(result -> ((Transaction) result).getStatus() == TransactionStatus.SUCCEEDED);
        assertThat(pocketService.getAll(dora.getId())).isEmpty();
        assertThat(balanceOf(dora)).isEqualByComparingTo("12.20");
    }

    private static PayRequest from(User payer) {
        return PayRequest.builder().wallet(walletOf(payer)).build();
    }

    @Test
    @DisplayName("A request that is paid four times at once is paid once")
    void whenARequestIsPaidTogether_thenItIsPaidOnce() throws Exception {
        UUID request = ask(dora, emil, "4.00");

        List<Transaction> results = atOnce(Collections.nCopies(4,
                orNull(() -> requestService.pay(emil, request, from(emil)))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(emil)).isEqualByComparingTo("16.00");
        assertThat(balanceOf(dora)).isEqualByComparingTo("24.00");
    }

    @Test
    @DisplayName("A request that is paid and cancelled at the same moment is either paid or cancelled")
    void whenARequestIsPaidAndCancelledTogether_thenOnlyOneOfThemHappens() throws Exception {
        UUID request = ask(dora, emil, "4.00");

        List<Object> results = atOnce(List.of(
                orNull(() -> requestService.pay(emil, request, from(emil))),
                orNull(() -> requestService.cancel(dora, request))));

        boolean paid = results.get(0) != null;
        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(emil)).isEqualByComparingTo(paid ? "16.00" : "20.00");
        assertThat(requestService.getAnswered(dora.getId())).extracting(RequestEntry::status)
                .containsExactly(paid ? PaymentRequestStatus.PAID : PaymentRequestStatus.CANCELLED);
    }

    @Test
    @DisplayName("Two people answering each other's requests at the same moment do not block each other")
    void whenRequestsCross_thenAllOfThemArePaid() throws Exception {
        List<Callable<Transaction>> payments = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            UUID toEmil = ask(dora, emil, "1.00");
            UUID toDora = ask(emil, dora, "2.00");
            payments.add(() -> requestService.pay(emil, toEmil, from(emil)));
            payments.add(() -> requestService.pay(dora, toDora, from(dora)));
        }

        atOnce(payments);

        assertThat(balanceOf(dora)).isEqualByComparingTo("17.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("23.00");
    }

    @Test
    @DisplayName("Setting the same budget four times at once sets it once")
    void whenABudgetIsSetTogether_thenThereIsOnlyOne() throws Exception {
        for (TransactionCategory category : Arrays.asList(TransactionCategory.GROCERIES, null)) {
            BudgetRequest request = BudgetRequest.builder().category(category).amount(BigDecimal.TEN).build();

            List<Budget> created = atOnce(Collections.nCopies(4, orNull(() -> budgetService.create(dora, request))));

            assertThat(created).filteredOn(Objects::nonNull).hasSize(1);
        }
        assertThat(budgetService.getProgress(dora.getId())).hasSize(2);
    }

    private UUID ask(User requester, User payer, String amount) {
        return requestService.ask(requester, AskRequest.builder().username(payer.getUsername())
                .amount(new BigDecimal(amount)).wallet(walletOf(requester)).build()).getId();
    }

    private Pocket createPocket() {
        return pocketService.create(dora, PocketRequest.builder().name("Holiday").wallet(walletOf(dora)).build());
    }

    private BigDecimal inPockets() {
        return pocketService.getAll(dora.getId()).stream()
                .map(Pocket::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Card createCard(String name, boolean singleUse) {
        return cardService.create(dora, CardRequest.builder()
                .name(name).wallet(walletOf(dora)).colour(CardColour.IRIS).singleUse(singleUse).build());
    }

    private Transaction pay(Card card, String amount) {
        return cardService.pay(dora, card.getId(), Shop.CORNER_MARKET, new BigDecimal(amount));
    }

    private Wallet openDollars() {
        switchToPremium(dora);
        walletService.topUp(dora, walletOf(dora), new BigDecimal("19.99"));
        return walletService.open(userService.getById(dora.getId()), "Dollars", Currency.getInstance("USD"));
    }

    private Transaction exchange(UUID from, UUID to, String amount, String quoted) {
        return exchangeService.exchange(userService.getById(dora.getId()), ExchangeRequest.builder()
                .from(from).to(to).amount(new BigDecimal(amount)).quoted(new BigDecimal(quoted)).build());
    }

    private BigDecimal balanceOf(UUID walletId) {
        return walletRepository.findById(walletId).orElseThrow().getBalance();
    }

    private Transaction switchToPremium(User user) {
        UpgradeRequest request = UpgradeRequest.builder()
                .period(SubscriptionPeriod.MONTHLY).walletId(walletOf(user)).build();
        return subscriptionService.upgrade(user, request, SubscriptionType.PREMIUM);
    }
}
