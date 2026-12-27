package app.web;

import app.analytics.model.AmountShare;
import app.analytics.service.AnalyticsService;
import app.budget.model.BudgetProgress;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.report.service.ReportService;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.dto.BudgetRequest;
import app.web.dto.CardRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Putting a payment into another category, and everything that counts by category afterwards. */
public class CategoryPagesTests extends SignedInPages {

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private AnalyticsService analyticsService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private ReportService reportService;

    /** Has €500.00 in Vault Zero and a card. */
    private User anna;

    private User boris;

    private Card card;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("480.00"));
        card = cardOf(anna);
        anna = reload(anna);
    }

    private Card cardOf(User owner) {
        return cardService.create(owner, CardRequest.builder()
                .name("Everyday").wallet(walletOf(owner).getId()).colour(CardColour.IRIS).build());
    }

    private Transaction buy(Shop shop, String amount) {
        return cardService.pay(anna, card.getId(), shop, new BigDecimal(amount));
    }

    private Transaction pay(User from, User to, String amount) {
        return walletService.transfer(from, TransferRequest.builder().walletId(walletOf(from).getId())
                .recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
    }

    private static MockHttpServletRequestBuilder only(Transaction payment, String category) {
        return put("/transactions/" + payment.getId() + "/category").param("category", category);
    }

    private static MockHttpServletRequestBuilder all(Transaction payment, String category) {
        return only(payment, category).param("all", "true");
    }

    /** What was spent on each category, as analytics shows it. */
    private Map<String, String> spentBy(User account) {
        forget();
        return analyticsService.summarise(account.getId(), account.getUsername(), null).getCategories().stream()
                .collect(Collectors.toMap(AmountShare::getName, share -> share.getAmount().toPlainString()));
    }

    private String pageOf(Transaction payment) throws Exception {
        forget();
        return page("/transactions/" + payment.getId(), anna);
    }

    /* ----------------------------------------------------- one payment */

    @Test
    @DisplayName("A payment can be put into another category, and the others at that shop stay where they are")
    void whenOneIsChanged_thenOnlyThatOneCountsForTheNewCategory() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        Transaction groceries = buy(Shop.CORNER_MARKET, "12.50");

        String html = sendAndFollow(only(dinner, "RESTAURANTS"), anna);

        assertThat(html).contains("This payment is in Restaurants now.", "Restaurants, change the category");
        assertThat(pageOf(groceries)).contains("Groceries, change the category");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Restaurants", "30.00", "Groceries", "12.50"));

        buy(Shop.CORNER_MARKET, "1.00");
        assertThat(spentBy(anna)).containsEntry("Groceries", "13.50");
    }

    @Test
    @DisplayName("It is still the same kind of payment: with the same shop, the same card and the same words")
    void whenAPaymentIsChanged_thenItIsStillACardPayment() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        buy(Shop.CORNER_MARKET, "12.50");

        String html = sendAndFollow(only(dinner, "TRANSFER"), anna);

        assertThat(html).contains("<h2>Corner Market</h2>", "Split this bill", "At Corner Market", "€42.50", "#send")
                .doesNotContain("Send again");
    }

    @Test
    @DisplayName("Money for a person can be in any category, and the page says so next to what it was")
    void whenATransferIsChanged_thenItIsStillOneToThatPerson() throws Exception {
        Transaction rent = pay(anna, boris, "300.00");

        String html = sendAndFollow(only(rent, "BILLS"), anna);

        assertThat(html).contains("Sent to boris99", "Bills, change the category", "Send again", "You and boris99");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Bills", "300.00"));
        assertThat(page("/transactions", anna)).contains("Sent, Bills, ");
    }

    @Test
    void whenAPlanIsPutElsewhere_thenItCountsThere() throws Exception {
        anna = switchTo(app.subscription.model.SubscriptionType.PREMIUM, anna);
        Transaction plan = transactionService.getLatestByUserId(anna.getId(), 5).stream()
                .filter(payment -> TransactionCategory.of(payment) == TransactionCategory.SUBSCRIPTION).findFirst().orElseThrow();

        assertThat(sendAndFollow(only(plan, "ENTERTAINMENT"), anna))
                .contains("<h2>Premium plan</h2>", "Entertainment, change the category").doesNotContain("All payments");
        assertThat(spentBy(anna)).containsOnlyKeys("Entertainment");
        assertThat(page("/transactions?q=plan payment", anna)).contains("Premium plan", "Plan payment, Entertainment, ");
    }

    @Test
    @DisplayName("The first category is one of the choices, and choosing it undoes the change")
    void whenTheFirstCategoryIsChosen_thenNothingIsLeftOfTheChange() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        send(only(dinner, "RESTAURANTS"), anna);

        send(only(dinner, "GROCERIES"), anna);

        assertThat(transactionService.getById(dinner.getId()).getChosenCategory()).isNull();
        assertThat(spentBy(anna)).isEqualTo(Map.of("Groceries", "30.00"));
    }

    /* ------------------------------------- everything at a shop or to a person */

    @Test
    @DisplayName("All payments at a shop: the earlier ones, and whatever is paid there from then on")
    void whenAllAreChanged_thenLaterPaymentsFollow() throws Exception {
        buy(Shop.CORNER_MARKET, "30.00");
        buy(Shop.NOODLE_HOUSE, "9.00");
        Transaction last = buy(Shop.CORNER_MARKET, "12.50");

        String html = sendAndFollow(all(last, "SHOPPING"), anna);
        buy(Shop.CORNER_MARKET, "7.50");

        assertThat(html).contains("All payments at Corner Market are in Shopping now. New ones will be, too.");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Shopping", "50.00", "Restaurants", "9.00"));
    }

    @Test
    @DisplayName("All payments to a person, but not what comes from them")
    void whenAllToSomebodyAreChanged_thenMoneyFromThemIsLeftAlone() throws Exception {
        pay(anna, boris, "100.00");
        Transaction back = pay(boris, anna, "5.00");
        Transaction last = pay(anna, boris, "110.00");

        String html = sendAndFollow(all(last, "BILLS"), anna);
        pay(anna, boris, "105.00");
        pay(boris, anna, "6.00");

        assertThat(html).contains("All payments to boris99 are in Bills now. New ones will be, too.");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Bills", "315.00"));
        assertThat(spentBy(boris)).as("what boris sent is theirs").isEqualTo(Map.of("Transfers", "11.00"));
        assertThat(transactionService.getAllByUserId(anna.getId()))
                .filteredOn(payment -> payment.getType() == TransactionType.DEPOSIT)
                .allMatch(payment -> payment.getChosenCategory() == null);
        assertThat(transactionService.getById(back.getId()).getChosenCategory()).isNull();
    }

    @Test
    @DisplayName("A later choice for one payment is an exception, and the next one follows the rule again")
    void whenOneIsChangedAfterAll_thenItIsAnException() throws Exception {
        Transaction first = buy(Shop.CORNER_MARKET, "30.00");
        send(all(first, "SHOPPING"), anna);

        send(only(first, "RESTAURANTS"), anna);
        buy(Shop.CORNER_MARKET, "2.00");

        assertThat(spentBy(anna)).isEqualTo(Map.of("Restaurants", "30.00", "Shopping", "2.00"));
    }

    @Test
    void whenAllAreChangedAgain_thenTheLastChoiceCounts() throws Exception {
        Transaction first = buy(Shop.CORNER_MARKET, "30.00");
        send(all(first, "SHOPPING"), anna);
        send(all(first, "RESTAURANTS"), anna);
        buy(Shop.CORNER_MARKET, "2.00");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Restaurants", "32.00"));

        send(all(first, "GROCERIES"), anna);
        buy(Shop.CORNER_MARKET, "1.00");

        assertThat(spentBy(anna)).isEqualTo(Map.of("Groceries", "33.00"));
    }

    @Test
    @DisplayName("Older transfers only have the names in their description")
    void whenOlderTransfersAreAmongThem_thenTheyAreChangedAsWell() throws Exception {
        older("Transfer anna2026 <> boris99 (20.00)", TransactionType.WITHDRAWAL, "20.00");
        older("Transfer anna2026 <> clara77 (7.00)", TransactionType.WITHDRAWAL, "7.00");
        Transaction now = pay(anna, boris, "10.00");

        send(all(now, "BILLS"), anna);

        assertThat(spentBy(anna)).isEqualTo(Map.of("Bills", "30.00", "Transfers", "7.00"));
    }

    @Test
    void whenAnOlderTransferIsWhereItStarts_thenNewOnesFollowToo() throws Exception {
        Transaction old = older("Transfer anna2026 <> boris99 (20.00)", TransactionType.WITHDRAWAL, "20.00");

        send(all(old, "BILLS"), anna);
        pay(anna, boris, "10.00");

        assertThat(spentBy(anna)).isEqualTo(Map.of("Bills", "30.00"));
    }

    private Transaction older(String description, TransactionType type, String amount) {
        String wallet = walletOf(anna).getId().toString();
        return transactionService.createNewTransaction(anna, wallet, wallet, new BigDecimal(amount), BigDecimal.TEN,
                walletOf(anna).getCurrency(), type, TransactionStatus.SUCCEEDED, Purpose.of(description), null);
    }

    @Test
    @DisplayName("Somebody can have the name of a shop. What is paid to them has nothing to do with it")
    void whenAPersonIsCalledLikeAShop_thenTheyAreKeptApart() throws Exception {
        User market = register("Corner Market");
        Transaction groceries = buy(Shop.CORNER_MARKET, "30.00");
        Transaction present = pay(anna, market, "8.00");

        send(all(groceries, "SHOPPING"), anna);
        pay(anna, market, "1.00");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Shopping", "30.00", "Transfers", "9.00"));

        send(all(present, "BILLS"), anna);
        buy(Shop.CORNER_MARKET, "3.00");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Shopping", "33.00", "Bills", "9.00"));
    }

    @Test
    @DisplayName("A pocket can have that name, too. Its money was not spent, so it has no category to choose")
    void whenAPocketIsCalledLikeAShop_thenItIsLeftAlone() throws Exception {
        Pocket pocket = pocketService.create(anna, PocketRequest.builder()
                .name("Corner Market").wallet(walletOf(anna).getId()).build());
        send(all(buy(Shop.CORNER_MARKET, "30.00"), "SHOPPING"), anna);

        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("5.00"));
        forget();

        Transaction saved = transactionService.getLatestByUserId(anna.getId(), 1).get(0);
        assertThat(saved.getCategory()).isEqualTo(TransactionCategory.POCKET);
        assertThat(saved.getChosenCategory()).isNull();
    }

    @Test
    @DisplayName("A payment that is stored again keeps its own category, whatever is chosen for new ones")
    void whenAnExceptionIsStoredAgain_thenItStaysOne() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        send(all(dinner, "SHOPPING"), anna);
        send(only(dinner, "RESTAURANTS"), anna);
        forget();

        transactionService.upsert(transactionService.getById(dinner.getId()));

        assertThat(spentBy(anna)).isEqualTo(Map.of("Restaurants", "30.00"));
    }

    @Test
    @DisplayName("Everybody has categories of their own")
    void whenSomebodyChangesAll_thenOthersKeepTheirs() throws Exception {
        send(all(buy(Shop.CORNER_MARKET, "30.00"), "SHOPPING"), anna);

        cardService.pay(boris, cardOf(boris).getId(), Shop.CORNER_MARKET, new BigDecimal("4.00"));

        assertThat(spentBy(boris)).isEqualTo(Map.of("Groceries", "4.00"));
    }

    /* ------------------------------------------------ what counts by category */

    @Test
    @DisplayName("Budgets count what is in their category now")
    void whenAPaymentIsChanged_thenTheBudgetsFollow() throws Exception {
        budgetService.create(anna, new BudgetRequest(TransactionCategory.GROCERIES, new BigDecimal("100")));
        budgetService.create(anna, new BudgetRequest(TransactionCategory.RESTAURANTS, new BigDecimal("100")));
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");

        send(all(dinner, "RESTAURANTS"), anna);
        Transaction next = buy(Shop.CORNER_MARKET, "60.00");

        Map<String, BigDecimal> spent = budgetService.getProgress(anna.getId()).stream()
                .collect(Collectors.toMap(BudgetProgress::getName, BudgetProgress::spent));
        assertThat(spent.get("Groceries")).isEqualByComparingTo("0");
        assertThat(spent.get("Restaurants")).isEqualByComparingTo("90");
        assertThat(budgetService.getChanges(transactionService.getById(next.getId())))
                .extracting(change -> change.after().getName()).containsExactly("Restaurants");
    }

    @Test
    @DisplayName("The search finds a payment by its new category and no longer by the first one")
    void whenAPaymentIsChanged_thenTheSearchFindsItThere() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        Transaction rent = pay(anna, boris, "300.00");
        send(only(dinner, "RESTAURANTS"), anna);
        send(only(rent, "BILLS"), anna);

        assertThat(page("/transactions?q=restaur", anna)).contains("Corner Market", "1 transaction<");
        assertThat(page("/transactions?q=grocer", anna)).doesNotContain("Corner Market");
        assertThat(page("/transactions?q=bills", anna)).contains("boris99", "1 transaction<");
    }

    @Test
    @DisplayName("Analytics leads to the payments of a category, in the same period")
    void whenACategoryIsOpened_thenItsPaymentsAreListed() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        buy(Shop.CORNER_MARKET, "12.50");
        buy(Shop.NOODLE_HOUSE, "9.00");
        send(only(dinner, "RESTAURANTS"), anna);

        assertThat(page("/analytics", anna))
                .contains("/transactions?type=WITHDRAWAL&amp;status=SUCCEEDED&amp;period=DAYS_30&amp;category=RESTAURANTS");
        assertThat(page("/analytics?period=all", anna))
                .contains("/transactions?type=WITHDRAWAL&amp;status=SUCCEEDED&amp;category=GROCERIES");
        assertThat(page("/transactions?category=RESTAURANTS", anna))
                .contains("2 transactions", "Noodle House", "-€30.00").doesNotContain("-€12.50")
                .as("a search stays in the category").contains("name=\"category\" value=\"RESTAURANTS\"");
        assertThat(page("/transactions?category=GROCERIES", anna)).contains("1 transaction<", "-€12.50");
        assertThat(page("/transactions?category=NONSENSE", anna)).contains("4 transactions");
    }

    @Test
    @DisplayName("Older transactions have no category of their own and are found all the same")
    void whenOlderOnesAreInACategory_thenTheyAreListedAsWell() throws Exception {
        Transaction old = older("Transfer anna2026 <> boris99 (20.00)", TransactionType.WITHDRAWAL, "20.00");
        older("Something from long ago", TransactionType.WITHDRAWAL, "3.00");

        assertThat(page("/transactions?category=TRANSFER", anna)).contains("1 transaction<", "-€20.00");
        assertThat(page("/transactions?category=OTHER", anna)).contains("1 transaction<", "-€3.00");
        send(only(old, "BILLS"), anna);
        assertThat(page("/transactions?category=TRANSFER", anna)).doesNotContain("-€20.00");
        assertThat(page("/transactions?category=BILLS", anna)).contains("1 transaction<", "-€20.00");
    }

    @Test
    @DisplayName("The reports for administrators are about payments, not about what people call them")
    void whenAPaymentIsChanged_thenTheReportsStayTheSame() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        forget();
        String before = reportService.create(LocalDate.now()).toString();

        send(all(dinner, "SUBSCRIPTION"), anna);

        assertThat(reportService.create(LocalDate.now()).toString()).isEqualTo(before);
    }

    /* ----------------------------------------------------- what stays as it is */

    @Test
    @DisplayName("Money that stayed with the same person has no category to choose, came in or was declined")
    void whenNothingWasSpent_thenThereIsNothingToChoose() throws Exception {
        Pocket pocket = pocketService.create(anna, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(anna).getId()).build());
        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("5.00"));
        buy(Shop.CORNER_MARKET, "9000");
        pay(boris, anna, "5.00");
        forget();
        List<Transaction> others = transactionService.getLatestByUserId(anna.getId(), 9);

        assertThat(others).extracting(TransactionCategory::of).containsExactlyInAnyOrder(
                TransactionCategory.GROCERIES, TransactionCategory.POCKET, TransactionCategory.TOP_UP,
                TransactionCategory.TRANSFER);
        for (Transaction other : others) {
            assertThat(pageOf(other)).as(other.getDescription()).doesNotContain("change-category");
            assertThat(sendAndFollow(only(other, "BILLS"), anna)).contains("Only money that was spent has a category.");
            assertThat(transactionService.getById(other.getId()).getChosenCategory()).isNull();
        }
    }

    @ParameterizedTest(name = "category \"{0}\"")
    @ValueSource(strings = {"", "NONSENSE", "POCKET", "EXCHANGE", "TOP_UP", "OWN_WALLETS", "ROUND_UP"})
    void whenTheCategoryMakesNoSense_thenNothingChanges(String category) throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");

        assertThat(sendAndFollow(all(dinner, category), anna))
                .contains("Choose a category", "data-open-now=\"true\"", "Groceries, change the category");
        assertThat(spentBy(anna)).isEqualTo(Map.of("Groceries", "30.00"));
    }

    @Test
    void whenThePaymentIsSomebodyElses_thenItIsNotFound() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        forget();

        mockMvc.perform(all(dinner, "BILLS").with(csrf()).with(user(as(boris, UserRole.USER))))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/transactions/" + UUID.randomUUID() + "/category").param("category", "BILLS")
                .with(csrf()).with(user(as(boris, UserRole.USER)))).andExpect(status().isNotFound());

        assertThat(spentBy(anna)).isEqualTo(Map.of("Groceries", "30.00"));
    }

    /* --------------------------------------------------------------- the form */

    @Test
    @DisplayName("The form offers everything money can be spent on, and the current category is chosen")
    void whenTheFormOpens_thenTheCurrentCategoryIsChosen() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        send(only(dinner, "RESTAURANTS"), anna);

        String form = pageOf(dinner).replaceAll("(?s).*<dialog", "<dialog");

        assertThat(form).contains("All payments at Corner Market, also new ones", "value=\"BILLS\"", "value=\"OTHER\"")
                .containsPattern("value=\"RESTAURANTS\"[^>]* checked")
                .doesNotContain("POCKET", "TOP_UP", "EXCHANGE");
        assertThat(form.split(" checked")).hasSize(2);
    }

    @Test
    void whenThePaymentWentToAPerson_thenTheFormNamesThem() throws Exception {
        assertThat(pageOf(pay(anna, boris, "3.00"))).contains("All payments to boris99, also new ones");
    }

    @Test
    @DisplayName("The form says where new payments go, so that nobody wonders about it later")
    void whenAllWereChanged_thenTheFormSaysSo() throws Exception {
        Transaction dinner = buy(Shop.CORNER_MARKET, "30.00");
        assertThat(pageOf(dinner)).doesNotContain("At the moment, new ones are put into");

        send(all(dinner, "SHOPPING"), anna);
        assertThat(pageOf(dinner)).contains("At the moment, new ones are put into Shopping.");
        assertThat(pageOf(buy(Shop.NOODLE_HOUSE, "3.00"))).doesNotContain("At the moment");

        send(all(dinner, "GROCERIES"), anna);
        assertThat(pageOf(dinner)).doesNotContain("At the moment");
    }

    @Test
    @DisplayName("The statement has the category of every movement")
    void whenTheStatementIsDownloaded_thenItHasTheCategories() throws Exception {
        send(only(pay(anna, boris, "300.00"), "BILLS"), anna);
        send(only(buy(Shop.CORNER_MARKET, "30.00"), "RESTAURANTS"), anna);

        assertThat(page("/transactions/statement", anna).lines().map(line -> line.replaceAll(".*,(.*),.*", "$1")))
                .containsExactly("Category", "\"Restaurants\"", "\"Bills\"", "\"Top-ups\"");
    }
}
