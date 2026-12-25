package app.wallet;

import app.budget.model.Budget;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.exchange.service.ExchangeService;
import app.pocket.model.Pocket;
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
import app.user.model.Country;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.repository.WalletRepository;
import app.wallet.service.WalletService;
import app.web.dto.AskRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.ExchangeRequest;
import app.web.dto.PocketRequest;
import app.web.dto.RegisterRequest;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Payments that arrive at the same moment. Not transactional like the other
 * tests, because every payment here has to commit on its own.
 */
@SpringBootTest
@ActiveProfiles("test")
@Timeout(60)
public class SimultaneousPaymentsTests {

    private static final Currency EUR = Currency.getInstance("EUR");

    @Autowired
    private UserService userService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private ExchangeService exchangeService;

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<User> users = new ArrayList<>();

    private User dora;

    private User emil;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
    }

    @AfterEach
    void cleanUp() {
        for (User user : users) {
            jdbcTemplate.update("delete from payment_request where requester_id in"
                    + " (select id from users where username = ?)", user.getUsername());
        }
        for (User user : users) {
            for (String table : List.of("transaction", "budget", "card", "pocket", "subscription", "wallet")) {
                jdbcTemplate.update("delete from " + table
                        + " where owner_id in (select id from users where username = ?)", user.getUsername());
            }
            jdbcTemplate.update("delete from users where username = ?", user.getUsername());
        }
        users.clear();
    }

    private User register(String username) {
        User user = userService.register(RegisterRequest.builder()
                .username(username).password("123123").country(Country.BULGARIA).build());
        users.add(user);
        return user;
    }

    private static UUID walletOf(User user) {
        return user.getWallets().get(0).getId();
    }

    private BigDecimal balanceOf(User user) {
        return walletRepository.findByOwnerUsername(user.getUsername()).stream()
                .map(Wallet::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Null where the request was turned down. */
    private static <T> Callable<T> orNull(Callable<T> request) {
        return () -> {
            try {
                return request.call();
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    private Callable<Transaction> payment(User from, User to, String amount) {
        return () -> walletService.transfer(from, TransferRequest.builder()
                .walletId(walletOf(from)).recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
    }

    /** Starts all of them at once and waits for their results. */
    private <T> List<T> atOnce(List<Callable<T>> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<T>> running = new ArrayList<>();
            for (Callable<T> request : requests) {
                running.add(threads.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> result : running) {
                results.add(result.get());
            }
            return results;
        } finally {
            threads.shutdown();
            assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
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
    @DisplayName("Closing a pocket four times at once returns its money once")
    void whenAPocketIsClosedTogether_thenItsMoneyReturnsOnce() throws Exception {
        Pocket pocket = createPocket();
        pocketService.moveIn(dora, pocket.getId(), new BigDecimal("15.00"));

        List<Pocket> results = atOnce(Collections.nCopies(4,
                orNull(() -> pocketService.close(dora, pocket.getId()))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("20.00");
        assertThat(pocketService.getAll(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("A request that is paid four times at once is paid once")
    void whenARequestIsPaidTogether_thenItIsPaidOnce() throws Exception {
        UUID request = ask(dora, emil, "4.00");

        List<Transaction> results = atOnce(Collections.nCopies(4,
                orNull(() -> requestService.pay(emil, request, walletOf(emil)))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balanceOf(emil)).isEqualByComparingTo("16.00");
        assertThat(balanceOf(dora)).isEqualByComparingTo("24.00");
    }

    @Test
    @DisplayName("A request that is paid and cancelled at the same moment is either paid or cancelled")
    void whenARequestIsPaidAndCancelledTogether_thenOnlyOneOfThemHappens() throws Exception {
        UUID request = ask(dora, emil, "4.00");

        List<Object> results = atOnce(List.of(
                orNull(() -> requestService.pay(emil, request, walletOf(emil))),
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
            payments.add(() -> requestService.pay(emil, toEmil, walletOf(emil)));
            payments.add(() -> requestService.pay(dora, toDora, walletOf(dora)));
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
