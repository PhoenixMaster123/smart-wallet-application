package app.web;

import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.group.service.GroupService;
import app.group.service.SettlementService;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.pocket.service.SharedPocketService;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.TransactionCategory;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.dto.AskRequest;
import app.web.dto.BillRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.ContributionRequest;
import app.web.dto.GroupRequest;
import app.web.dto.PocketRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.SettleRequest;
import app.web.dto.TransferRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Somebody has pressed "Hide amounts". No page may show one then, whatever is on it. */
public class HiddenAmountsTests extends SignedInPages {

    /** "€12.00", "¥1,000" or "CHF 12.00", wherever it stands: also in a list of choices and in what is read out. */
    private static final Pattern AMOUNT = Pattern.compile("(?:\\p{Sc}|[A-Z]{3}\u00a0)-?[\\d,.]*\\d");

    @Autowired
    private CardService cardService;

    @Autowired
    private RecurringPaymentService recurringService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private SharedPocketService sharedPocketService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupLedger ledger;

    @Autowired
    private GroupBillService billService;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private NotificationRepository notificationRepository;

    private User anna;

    private User boris;

    /** Somebody who uses everything that has an amount. */
    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = switchTo(SubscriptionType.ULTIMATE, register("anna2026"));
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("1234.56"));
        walletService.open(anna, "Zurich", Currency.getInstance("CHF"));
        forget();
        anna = reload(anna);

        Card card = cardService.create(anna, CardRequest.builder()
                .name("Everyday").wallet(walletOf(anna).getId()).colour(CardColour.IRIS).build());
        cardService.setLimit(anna, card.getId(), new BigDecimal("300"));
        cardService.pay(anna, card.getId(), Shop.CORNER_MARKET, new BigDecimal("41.17"));
        recurringService.pay(anna, card.getId(), Shop.MAGPIE_MUSIC, new BigDecimal("9.99"), Frequency.MONTHLY);
        Pocket pocket = pocketService.create(anna, PocketRequest.builder().name("Holiday")
                .wallet(walletOf(anna).getId()).targetAmount(new BigDecimal("600"))
                .targetDate(LocalDate.now().plusMonths(6)).build());
        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("75.25"));
        saveTogether(anna, pocket.getId(), boris, "6.54");
        pocketService.takeOut(anna, pocket.getId(), new BigDecimal("77.77"));
        saveTogether(boris, pocketOfBoris("Bicycle"), anna, "5.43");
        sharedPocketService.invite(boris, pocketOfBoris("Tent"), "anna2026");
        budgetService.create(anna, BudgetRequest.builder().amount(new BigDecimal("200")).build());
        walletService.transfer(anna, transfer(anna, boris, "13.13"));
        walletService.transfer(boris, transfer(boris, anna, "2.22"));
        requestService.ask(boris, AskRequest.builder().amount(new BigDecimal("8.88"))
                .wallet(walletOf(boris).getId()).username("anna2026").note("Taxi").build());
        requestService.ask(anna, AskRequest.builder().amount(new BigDecimal("7.77"))
                .wallet(walletOf(anna).getId()).username("boris99").build());
        scheduleService.create(anna, ScheduleRequest.builder().amount(new BigDecimal("19.19"))
                .wallet(walletOf(anna).getId()).username("boris99").frequency(Frequency.MONTHLY)
                .firstDay(LocalDate.now().plusDays(3)).build());
        for (String text : List.of("boris99 sent you €2.22", "CHF\u00a01,000.00 to go")) {
            notificationRepository.save(Notification.builder().owner(anna).kind(NotificationKind.MONEY_RECEIVED)
                    .title(text).detail("€1,234.56 of €2,000.00 left this month").link("/home")
                    .createdOn(LocalDateTime.now()).build());
        }
        forget();
        anna = reload(anna);
    }

    private UUID pocketOfBoris(String name) {
        return pocketService.create(boris, PocketRequest.builder().name(name).wallet(walletOf(boris).getId())
                .targetAmount(new BigDecimal("321")).build()).getId();
    }

    private void saveTogether(User owner, UUID pocketId, User other, String amount) {
        sharedPocketService.invite(owner, pocketId, other.getUsername());
        sharedPocketService.join(other, pocketId);
        sharedPocketService.add(other, pocketId, ContributionRequest.builder()
                .amount(new BigDecimal(amount)).wallet(walletOf(other).getId()).build());
    }

    private static TransferRequest transfer(User from, User to, String amount) {
        return TransferRequest.builder().walletId(walletOf(from).getId())
                .recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build();
    }

    private String hidden(String path, UserRole role) throws Exception {
        return hidden(get(path), role);
    }

    private String hidden(MockHttpServletRequestBuilder request, UserRole role) throws Exception {
        return mockMvc.perform(request.cookie(new Cookie("amounts", "hidden")).with(user(as(anna, role))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static Set<String> amountsIn(String html) {
        return new TreeSet<>(AMOUNT.matcher(html).results().map(MatchResult::group).toList());
    }

    private String latest(TransactionCategory category) {
        return transactionService.getAllByUserId(anna.getId()).stream()
                .filter(transaction -> TransactionCategory.of(transaction) == category)
                .findFirst().orElseThrow().getId().toString();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Only prices, examples and what is about to be confirmed can still be read")
    @CsvSource(delimiter = '|', textBlock = """
            /home                              | €49.99
            /wallets                           | €20 €50 €100 €250 CHF 20 CHF 50 CHF 100 CHF 250
            /cards                             |
            /pockets                           | €4.30 €0.70
            /transfers                         |
            /requests                          | €8.88 €7.77 CHF 8.22
            /requests/split?amount=30&people=boris99 | €15.00
            /scheduled                         | €19.19
            /exchange?amount=100               | €100.00 €0.00 CHF 92.49
            /transactions                      |
            /analytics                         |
            /budgets                           |
            /subscriptions                     | €19.99 €49.99 €199.99 €499.99 CHF 18.49
            /subscriptions/history             | €49.99
            /notifications                     |
            /security                          |
            """)
    void whenAmountsAreHidden_thenThePageHasNone(String path, String allowed) throws Exception {
        String shown = page(path, anna);
        String html = hidden(path, UserRole.USER);

        List<String> prices = allowed == null ? List.of()
                : Arrays.stream(allowed.split("(?<=\\d) ")).map(price -> price.replace("CHF ", "CHF\u00a0")).toList();
        assertThat(amountsIn(html)).allMatch(amount -> prices.contains(amount) || prices.contains(amount + ".00"));
        // On these two there is nothing to hide
        if (!List.of("/security", "/subscriptions/history").contains(path)) {
            assertThat(amountsIn(shown)).anyMatch(amount -> !prices.contains(amount));
            assertThat(html).contains("••••");
        }
    }

    @Test
    @DisplayName("A payment, a statement and the reports hide theirs too")
    void whenAmountsAreHidden_thenThePagesOfOneThingHaveNone() throws Exception {
        for (TransactionCategory category : List.of(TransactionCategory.GROCERIES, TransactionCategory.ENTERTAINMENT,
                TransactionCategory.POCKET, TransactionCategory.SUBSCRIPTION, TransactionCategory.TRANSFER)) {
            assertThat(amountsIn(hidden("/transactions/" + latest(category), UserRole.USER))).as(category.name())
                    .isEmpty();
        }
        String statement = "/wallets/%s/statement".formatted(walletOf(anna).getId());
        assertThat(amountsIn(page(statement, anna))).hasSizeGreaterThan(5);
        assertThat(amountsIn(hidden(statement, UserRole.USER))).isEmpty();
        assertThat(amountsIn(hidden("/reports", UserRole.ADMIN))).isEmpty();
    }

    @Test
    void whenAmountsAreHidden_thenThoseOfOthersInAPocketAreToo() throws Exception {
        assertThat(page("/pockets", anna)).contains("€6.54", "€5.43", "€321.00", "-€77.77");

        assertThat(hidden("/pockets", UserRole.USER)).contains("Bicycle", "Tent", "still in it")
                .doesNotContain("6.54", "5.43", "321", "77.77");
        assertThat(hidden("/close-account", UserRole.USER)).doesNotContain("5.43");
    }

    private static UUID member(GroupState state, User person) {
        return state.of(person.getId()).member();
    }

    @Test
    @DisplayName("In a group, only what is about to be paid can still be read")
    void whenAmountsAreHidden_thenThoseInAGroupAreToo() throws Exception {
        User clara = register("clara_m");
        UUID vienna = groupService.create(anna, GroupRequest.builder().name("Vienna")
                .currency(Currency.getInstance("EUR")).people("boris99 clara_m").build()).getId();
        for (User person : List.of(boris, clara)) {
            groupService.join(person, vienna);
        }
        GroupState state = ledger.getState(vienna);
        List<UUID> everybody = state.people().stream().map(GroupPerson::member).toList();
        for (User payer : List.of(boris, clara)) {
            billService.add(payer, vienna, BillRequest.builder().amount(new BigDecimal("33.45")).description("Dinner")
                    .paidBy(member(state, payer)).people(everybody).build());
        }
        settlementService.pay(anna, vienna, member(state, boris), SettleRequest.builder()
                .amount(new BigDecimal("11.15")).wallet(walletOf(anna).getId()).build());
        String group = "/groups/" + vienna;

        assertThat(amountsIn(page("/groups", anna))).containsExactly("€11.15");
        assertThat(amountsIn(hidden("/groups", UserRole.USER))).isEmpty();
        assertThat(amountsIn(page(group, anna))).contains("€11.15", "€33.45");
        assertThat(amountsIn(hidden(group, UserRole.USER))).containsExactly("CHF\u00a010.32", "€11.15");
        assertThat(hidden(group, UserRole.USER)).contains("Pay €11.15").doesNotContain("33.45");
        assertThat(amountsIn(hidden(group + "/bill?amount=30&paidBy=" + member(state, anna) + "&people="
                + member(state, boris), UserRole.USER))).containsExactly("€30.00");
        assertThat(hidden("/close-account", UserRole.USER)).doesNotContain("11.15");
    }

    @Test
    @DisplayName("Paper with dots on it is of no use, so there is another button in place of the one for printing")
    void whenAmountsAreHidden_thenAStatementCannotBePrinted() throws Exception {
        String statement = "/wallets/%s/statement".formatted(walletOf(anna).getId());

        // The menu has the same words, but its icon is not right before them
        assertThat(page(statement, anna)).contains("Print or save as PDF").doesNotContain("</svg>Show amounts");
        assertThat(hidden(statement, UserRole.USER)).doesNotContain("Print or save as PDF")
                .contains("</svg>Show amounts");
    }

    @Test
    @DisplayName("The balance is one word then, without the smaller part after the decimal point")
    void whenAmountsAreHidden_thenTheHomePageSaysSo() throws Exception {
        String html = hidden("/home", UserRole.USER);

        assertThat(html).contains("<span>€••••</span><span class=\"minor\"></span>");
        assertThat(html).contains("data-amounts=\"shown\"", "aria-label=\"Show amounts\"")
                .doesNotContain("data-amounts=\"hidden\"");
        assertThat(page("/home", anna)).contains("data-amounts=\"hidden\"", "aria-label=\"Hide amounts\"")
                .doesNotContain("data-amounts=\"shown\"");
    }

    @ParameterizedTest
    @CsvSource({"shown", "HIDDEN", "''", "1"})
    void whenTheCookieSaysSomethingElse_thenAmountsAreThere(String value) throws Exception {
        String html = mockMvc.perform(get("/home").cookie(new Cookie("amounts", value))
                .with(user(as(anna, UserRole.USER)))).andReturn().getResponse().getContentAsString();

        assertThat(html).doesNotContain("••••").contains("aria-label=\"Hide amounts\"");
    }

    @Test
    @DisplayName("What a form has done is said without the amount, and the money has moved all the same")
    void whenMoneyIsAdded_thenTheNoticeHidesIt() throws Exception {
        BigDecimal before = walletOf(anna).getBalance();
        String wallet = walletOf(anna).getId().toString();

        MvcResult sent = send(post("/wallets/%s/top-ups".formatted(wallet)).param("amount", "33.33")
                .cookie(new Cookie("amounts", "hidden")), anna);

        assertThat(sent.getFlashMap().get("notice")).isEqualTo("€•••• added to Vault Zero.");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo(before.add(new BigDecimal("33.33")));
    }

    @Test
    @DisplayName("Whoever asks for the file wants the numbers")
    void whenTheActivityIsDownloaded_thenItIsComplete() throws Exception {
        assertThat(hidden("/transactions/statement", UserRole.USER)).contains("41.17").doesNotContain("••••");
    }
}
