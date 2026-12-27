package app.web;

import app.budget.model.Budget;
import app.budget.repository.BudgetRepository;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.RecurringPayment;
import app.card.model.Shop;
import app.card.repository.RecurringPaymentRepository;
import app.card.service.BlockedShopService;
import app.card.service.CardService;
import app.event.ScheduleEnded;
import app.exchange.model.ExchangeOrder;
import app.exchange.model.RateAlert;
import app.exchange.repository.ExchangeOrderRepository;
import app.exchange.repository.RateAlertRepository;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.model.ScheduledTransfer;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.SubscriptionStatus;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.AskRequest;
import app.web.dto.CardRequest;
import app.web.dto.EditProfileRequest;
import app.web.dto.PocketRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.TransferRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/** Leaving for good. Everybody starts with €20.00 in Vault Zero. */
@RecordApplicationEvents
class ClosingPagesTests extends LoginPages {

    private static final String PAGE = "/close-account";
    private static final String FORM = "action=\"/close-account\"";

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private CardService cardService;

    @Autowired
    private RecurringPaymentRepository recurringRepository;

    @Autowired
    private BlockedShopService blockedShopService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private PlanRenewalService renewalService;

    @Autowired
    private RateAlertRepository alertRepository;

    @Autowired
    private ExchangeOrderRepository orderRepository;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationEvents events;

    private User anna;

    private User boris;

    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        anna = register("anna2026");
        boris = register("boris99");
        session = logIn(anna);
    }

    private Transaction pay(User from, User to, String amount) {
        Transaction payment = walletService.transfer(from, TransferRequest.builder().walletId(walletOf(from).getId())
                .recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
        forget();
        return payment;
    }

    /** Leaves nothing in the wallet of the user. */
    private void spendEverything(User user) {
        Wallet wallet = walletOf(reload(user));
        walletService.withdrawal(user, wallet.getId(), wallet.getBalance(), "Everything");
        forget();
    }

    private static MockHttpServletRequestBuilder close(String password) {
        return post(PAGE).param("password", password);
    }

    private void closeAccount() throws Exception {
        submit(close(PASSWORD), session).andExpect(redirectedUrl("/login"));
    }

    private void createPocket(String name, String amount) {
        Pocket pocket = pocketService.create(anna, PocketRequest.builder().name(name).wallet(walletOf(anna).getId()).build());
        forget();
        if (!amount.equals("0")) {
            pocketService.moveIn(anna, pocket.getId(), new BigDecimal(amount));
            forget();
        }
    }

    private ScheduledTransfer schedule(User from, User to, String amount) {
        ScheduledTransfer transfer = scheduleService.create(from, ScheduleRequest.builder().wallet(walletOf(from).getId())
                .username(to.getUsername()).amount(new BigDecimal(amount)).frequency(Frequency.MONTHLY)
                .firstDay(LocalDate.now().plusDays(3)).build());
        forget();
        return transfer;
    }

    private void ask(User requester, User payer, String amount) {
        requestService.ask(requester, AskRequest.builder().wallet(walletOf(requester).getId())
                .username(payer.getUsername()).amount(new BigDecimal(amount)).build());
        forget();
    }

    private int countOf(String table) {
        return jdbcTemplate.queryForObject(("select count(*) from %s where owner_id in "
                + "(select id from users where username = 'anna2026')").formatted(table), Integer.class);
    }

    private String usersPage() throws Exception {
        return page("/users", boris, UserRole.ADMIN).replaceAll("\\s+", " ");
    }

    /* ------------------------------------------------------------ before it */

    @Test
    @DisplayName("The profile leads to the page. The one of somebody else, which an admin can open, does not")
    void whenTheProfileIsOpen_thenTheAccountCanBeClosedFromThere() throws Exception {
        assertThat(page("/users/" + anna.getId() + "/profile", session)).contains("href=\"/close-account\"");
        assertThat(page("/users/" + boris.getId() + "/profile", anna, UserRole.ADMIN))
                .contains("boris99").doesNotContain("/close-account");
    }

    @Test
    void whenThereIsMoney_thenThePageSaysWhere_andHasNoForm() throws Exception {
        createPocket("Holiday", "4.50");
        createPocket("Empty one", "0");

        assertThat(page(PAGE, session)).contains("Vault Zero", "Still has €15.50. Send it, or pay with a card.",
                        "href=\"/transfers?wallet=" + walletOf(anna).getId() + "\"",
                        "Holiday", "Still has €4.50. Take it out", ">Go to pockets</a>")
                .doesNotContain(FORM, "Empty one", "Administrator");
    }

    @Test
    void whenThereIsNothingLeft_thenThePageAsksForThePassword_andSaysWhatHappens() throws Exception {
        spendEverything(anna);

        assertThat(page(PAGE, session)).contains(FORM, "Your password", "anna2026")
                .doesNotContain("Vault Zero", "Still has", "plan ends");
    }

    @Test
    void whenThePlanWasPaid_thenThePageSaysThatItEnds() throws Exception {
        switchTo(SubscriptionType.PREMIUM, anna);
        spendEverything(anna);

        assertThat(page(PAGE, session)).contains("Your Premium plan ends");
    }

    @Test
    @DisplayName("Whatever the browser sends, an account with money in it stays open")
    void whenThereIsMoney_thenItIsNotClosed() throws Exception {
        createPocket("Holiday", "20");

        assertThat(submitAndFollow(close(PASSWORD), session))
                .contains("Your account is still open", "Holiday", "Still has €20.00.").doesNotContain("Vault Zero");

        assertSignedIn(session);
        assertThat(reload(anna).isClosed()).isFalse();
    }

    @Test
    void whenAWalletWithMoneyIsFrozen_thenThePageSaysWhatComesFirst() throws Exception {
        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        forget();

        assertThat(page(PAGE, session))
                .contains("Vault Zero", "Still has €20.00 and is frozen. Unfreeze it first.", ">Go to wallets</a>")
                .doesNotContain("/transfers?wallet=");
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            321321, This is not your password.
            '',     Enter your password
            """)
    void whenThePasswordIsWrong_thenTheAccountStays(String password, String problem) throws Exception {
        spendEverything(anna);

        assertThat(submitAndFollow(close(password), session)).contains(problem, "aria-invalid=\"true\"", FORM);

        assertThat(reload(anna).isClosed()).isFalse();
        logIn(anna);
    }

    @Test
    @DisplayName("Somebody has to stay who can let the others in. One who is deactivated cannot do that")
    void whenTheyAreTheOnlyAdministrator_thenAnotherOneComesFirst() throws Exception {
        spendEverything(anna);
        userService.switchRole(anna.getId());
        userService.switchRole(boris.getId());
        userService.switchStatus(boris.getId());
        forget();

        assertThat(page(PAGE, session)).contains("You are the only one who can let others in.", ">Go to users</a>")
                .doesNotContain(FORM);
        submit(close(PASSWORD), session).andExpect(redirectedUrl(PAGE));

        assertThat(reload(anna).isClosed()).isFalse();
        assertThat(reload(anna).getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void whenAnotherAdministratorStays_thenOneCanLeave() throws Exception {
        spendEverything(anna);
        userService.switchRole(anna.getId());
        userService.switchRole(boris.getId());
        forget();
        assertThat(page(PAGE, session)).contains(FORM).doesNotContain("the only one who can");

        closeAccount();

        assertThat(reload(anna).getRole()).isEqualTo(UserRole.USER);
    }

    /* ------------------------------------------------------------- after it */

    @Test
    void whenItIsClosed_thenNobodyIsLoggedIn_andNobodyCanLogInAnyMore() throws Exception {
        MockHttpSession phone = logIn(anna);
        MockHttpSession ofBoris = logIn(boris);
        spendEverything(anna);

        MvcResult closed = submit(close(PASSWORD), session).andExpect(redirectedUrl("/login")).andReturn();

        assertThat(mockMvc.perform(get("/login").flashAttrs(closed.getFlashMap())).andReturn()
                .getResponse().getContentAsString()).contains("Your account is closed.", "role=\"status\"");
        assertThat(session.isInvalid()).isTrue();
        assertNotSignedIn(phone);
        assertSignedIn(ofBoris);
        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void whenItIsClosed_thenOnlyTheUsernameIsLeftOfThePerson() throws Exception {
        String address = "anna@example.com";
        userService.updateProfile(EditProfileRequest.builder().firstName("Anna").lastName("Petrova").email(address)
                .profilePicture("https://example.com/anna.png").build(), anna.getId());
        spendEverything(anna);
        String password = anna.getPassword();

        closeAccount();

        User closed = reload(anna);
        assertThat(closed.getUsername()).isEqualTo("anna2026");
        assertThat(closed.isClosed()).isTrue();
        assertThat(closed.isActive()).isFalse();
        assertThat(closed.getFirstName()).isNull();
        assertThat(closed.getLastName()).isNull();
        assertThat(closed.getEmail()).isNull();
        assertThat(closed.getProfilePicture()).isNull();
        assertThat(closed.getCountry()).isNull();
        assertThat(closed.getPassword()).isNotEqualTo(password);

        // The address is free again, the name is not: payments of others mention it
        userService.updateProfile(EditProfileRequest.builder().email(address).build(), boris.getId());
        assertThat(mockMvc.perform(post("/register").with(csrf()).param("username", "anna2026")
                .param("password", "river-77-blue").param("country", "BULGARIA")).andReturn()
                .getResponse().getContentAsString()).contains("This username is already taken.");
    }

    @Test
    void whenItIsClosed_thenEverythingThatBelongedToItIsGone_butThePayments() throws Exception {
        turnOnTwoStep(anna);
        Card card = cardService.create(anna, CardRequest.builder().name("Everyday").wallet(walletOf(anna).getId())
                .colour(CardColour.IRIS).build());
        recurringRepository.save(RecurringPayment.builder().owner(anna).card(card).shop(Shop.MAGPIE_MUSIC)
                .amount(BigDecimal.TEN).frequency(Frequency.MONTHLY).firstDay(LocalDate.now())
                .nextDate(LocalDate.now().plusMonths(1)).createdOn(LocalDateTime.now()).build());
        blockedShopService.setBlocked(anna, Shop.CORNER_MARKET, true);
        createPocket("Holiday", "0");
        budgetRepository.save(Budget.builder().owner(anna).amount(BigDecimal.TEN)
                .createdOn(LocalDateTime.now()).build());
        alertRepository.save(RateAlert.builder().owner(anna).fromCurrency(Currency.getInstance("EUR"))
                .toCurrency(Currency.getInstance("USD")).target(BigDecimal.TEN).rising(true)
                .createdOn(LocalDateTime.now()).build());
        orderRepository.save(ExchangeOrder.builder().owner(anna).fromWallet(walletOf(anna)).toWallet(walletOf(anna))
                .amount(BigDecimal.TEN).target(BigDecimal.TEN).createdOn(LocalDateTime.now()).build());
        Transaction payment = pay(anna, boris, "20");
        submit(put("/transactions/" + payment.getId() + "/category").param("category", "SHOPPING")
                .param("all", "true"), session);
        notificationRepository.save(Notification.builder().owner(anna).kind(NotificationKind.MONEY_RECEIVED)
                .title("boris99 sent you €1.00").link("/home").createdOn(LocalDateTime.now()).build());
        schedule(anna, boris, "5");
        List<String> tables = List.of("card", "pocket", "budget", "rate_alert", "exchange_order", "category_rule",
                "notification", "two_step", "known_browser", "scheduled_transfer", "recurring_payment",
                "blocked_shop");
        assertThat(tables).allSatisfy(table -> assertThat(countOf(table)).as(table).isEqualTo(1));

        closeAccount();

        assertThat(tables).allSatisfy(table -> assertThat(countOf(table)).as(table).isZero());
        assertThat(transactionService.getAllByUserId(anna.getId())).hasSize(1);
        assertThat(page("/transactions", boris)).contains("anna2026", "€20.00");
    }

    @Test
    void whenItIsClosed_thenNobodyCanSendMoneyThereOrAskForAny() throws Exception {
        String reason = "anna2026 has closed their account.";
        String wallet = walletOf(boris).getId().toString();
        spendEverything(anna);
        closeAccount();

        List<MockHttpServletRequestBuilder> forms = List.of(
                post("/requests").param("wallet", wallet).param("username", "anna2026").param("amount", "5"),
                post("/scheduled").param("wallet", wallet).param("username", "anna2026").param("amount", "5")
                        .param("frequency", "ONCE").param("firstDay", LocalDate.now().plusDays(1).toString()));
        for (MockHttpServletRequestBuilder form : forms) {
            assertThat(sendAndFollow(form, boris)).contains(reason);
        }
        // These two have a page of their own, which comes back with what is wrong
        for (MockHttpServletRequestBuilder form : List.of(
                post("/requests/split").param("wallet", wallet).param("people", "anna2026").param("amount", "5"),
                post("/transfers").param("walletId", wallet).param("recipientUsername", "anna2026")
                        .param("amount", "5"))) {
            assertThat(send(form, boris).getResponse().getContentAsString()).contains(reason);
        }
        assertThat(walletOf(reload(boris)).getBalance()).isEqualByComparingTo("20.00");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void whenItIsClosed_thenWhatWasOpenBetweenThemAndOthersEnds() throws Exception {
        spendEverything(anna);
        ask(boris, anna, "5");
        ask(anna, boris, "3");
        schedule(boris, anna, "7");
        schedule(boris, register("clara88"), "8");
        schedule(anna, boris, "9");

        closeAccount();

        assertThat(requestService.getOpen(boris.getId())).isEmpty();
        assertThat(requestService.getAnswered(boris.getId())).extracting(entry -> entry.status().name())
                .containsExactlyInAnyOrder("DECLINED", "CANCELLED");
        assertThat(scheduleService.getComingUp(boris.getId())).extracting(entry -> entry.recipient())
                .containsExactly("clara88");
        assertThat(scheduleService.getComingUp(anna.getId())).isEmpty();
        assertThat(events.stream(ScheduleEnded.class)).singleElement().satisfies(event -> {
            assertThat(event.transfer().getOwner().getUsername()).isEqualTo("boris99");
            assertThat(event.transfer().getAmount()).isEqualByComparingTo("7");
        });
    }

    @Test
    @DisplayName("What was sent once stays on the page of the one who has sent it")
    void whenATransferWasMadeAlready_thenItStays() throws Exception {
        ScheduledTransfer sent = scheduleService.create(boris, ScheduleRequest.builder().wallet(walletOf(boris).getId())
                .username("anna2026").amount(new BigDecimal("2")).frequency(Frequency.ONCE)
                .firstDay(LocalDate.now().plusDays(1)).build());
        forget();
        scheduleService.payNext(sent.getId(), LocalDate.now().plusDays(1));
        spendEverything(anna);

        closeAccount();

        assertThat(scheduleService.getDone(boris.getId())).hasSize(1);
        assertThat(events.stream(ScheduleEnded.class)).isEmpty();
    }

    @Test
    void whenThePlanWasPaid_thenItEnds_andIsNeverPaidAgain() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        spendEverything(anna);

        closeAccount();

        assertThat(reload(anna).getSubscriptions()).extracting(plan -> plan.getStatus())
                .doesNotContain(SubscriptionStatus.ACTIVE);
        assertThat(renewalService.findDue(LocalDate.now().plusYears(2))).isEmpty();
    }

    /* ----------------------------------------------------------- the others */

    @Test
    void whenItIsClosed_thenAdministratorsSeeThat_andCannotOpenItAgain() throws Exception {
        assertThat(usersPage()).contains("/users/" + anna.getId() + "/status");
        spendEverything(anna);
        closeAccount();

        assertThat(usersPage()).contains(">Closed<", "Closed on " + new ViewFormat().date(LocalDateTime.now()))
                .doesNotContain("/users/" + anna.getId() + "/status", "/users/" + anna.getId() + "/role");
        assertThat(page("/users/" + anna.getId() + "/profile", boris, UserRole.ADMIN))
                .contains("anna2026", ">Closed<").doesNotContain("Save changes");

        // From a page that was open before
        String account = "/users/" + anna.getId();
        for (MockHttpServletRequestBuilder form : List.of(patch(account + "/status"), patch(account + "/role"),
                put(account + "/profile").param("firstName", "Anna"))) {
            mockMvc.perform(form.with(csrf()).with(user(as(boris, UserRole.ADMIN))));
            forget();
        }
        User closed = reload(anna);
        assertThat(closed.isActive()).isFalse();
        assertThat(closed.getRole()).isEqualTo(UserRole.USER);
        assertThat(closed.getFirstName()).isNull();
    }

    @Test
    void whenItIsClosed_thenItDoesNotCountInTheReport() throws Exception {
        spendEverything(anna);
        String before = page("/reports", boris, UserRole.ADMIN);

        closeAccount();

        String after = page("/reports", boris, UserRole.ADMIN);
        for (String figure : List.of("Registered", "Wallets")) {
            assertThat(read(figure, after)).as(figure).isEqualTo(read(figure, before) - 1);
        }
    }

    private static int read(String figure, String report) {
        return Integer.parseInt(report.replaceAll("\\s+", " ")
                .replaceAll(".*<dt>%s</dt> ?<dd[^>]*>(\\d+)<.*".formatted(figure), "$1"));
    }

    @Test
    void whenItIsClosed_thenTheNameIsNotSuggestedAnyMore() throws Exception {
        pay(boris, anna, "5");
        pay(boris, register("clara88"), "5");
        assertThat(page("/transfers", boris)).contains("value=\"anna2026\"", "value=\"clara88\"");
        spendEverything(anna);

        closeAccount();

        assertThat(page("/transfers", boris)).contains("value=\"clara88\"").doesNotContain("value=\"anna2026\"");
    }

    @ParameterizedTest
    @CsvSource({"GET", "POST"})
    void whenNobodyIsLoggedIn_thenThePageAsksForTheLogin(String method) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), PAGE).with(csrf()))
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    @DisplayName("A card payment before it stays in the activity, also without the card")
    void whenACardHasPaid_thenThePaymentStays() throws Exception {
        Card card = cardService.create(anna, CardRequest.builder().name("Everyday").wallet(walletOf(anna).getId())
                .colour(CardColour.IRIS).build());
        cardService.pay(anna, card.getId(), Shop.CORNER_MARKET, new BigDecimal("20"));
        forget();

        closeAccount();

        assertThat(transactionService.getAllByUserId(anna.getId())).singleElement()
                .satisfies(payment -> assertThat(payment.getCard().name()).isEqualTo("Everyday"));
    }
}
