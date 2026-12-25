package app.web;

import app.analytics.model.AmountShare;
import app.analytics.service.AnalyticsService;
import app.budget.model.BudgetProgress;
import app.budget.model.BudgetState;
import app.budget.service.BudgetService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** What somebody wants to spend in a month, and how much of it is left. */
public class BudgetPagesTests extends SignedInPages {

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private AnalyticsService analyticsService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    /** Has €500.00 in Vault Zero and a card. */
    private User anna;

    private User boris;

    private Card card;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("480.00"));
        card = cardFrom(walletOf(anna));
        anna = reload(anna);
    }

    private Card cardFrom(Wallet wallet) {
        return cardService.create(anna, CardRequest.builder()
                .name("Everyday").wallet(wallet.getId()).colour(CardColour.IRIS).build());
    }

    private Transaction buy(Shop shop, String amount) {
        return cardService.pay(anna, card.getId(), shop, new BigDecimal(amount));
    }

    private Transaction pay(User from, User to, String amount) {
        return walletService.transfer(from, TransferRequest.builder().walletId(walletOf(from).getId())
                .recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
    }

    private static MockHttpServletRequestBuilder budget(String category, String amount) {
        return post("/budgets").param("category", category).param("amount", amount);
    }

    private BudgetProgress of(String name) {
        forget();
        return budgetService.getProgress(anna.getId()).stream()
                .filter(budget -> budget.getName().equals(name)).findFirst().orElseThrow();
    }

    /* ------------------------------------------------------------ the page */

    @Test
    void whenThereAreNoBudgets_thenThePageSaysWhatTheyAreFor() throws Exception {
        assertThat(page("/budgets", anna)).contains("No budgets yet", "data-open=\"new-budget\"")
                .doesNotContain("days left");
        assertThat(page("/home", anna)).doesNotContain("href=\"/budgets\"");
    }

    @Test
    void whenAnalyticsAndBudgetsAreOpen_thenEachLeadsToTheOther() throws Exception {
        assertThat(page("/analytics", anna)).contains("<a href=\"/budgets\">Budgets</a>");
        assertThat(page("/budgets", anna)).contains("<a href=\"/analytics\">Spending</a>");
    }

    @Test
    @DisplayName("A budget counts what was already spent this month")
    void whenABudgetIsSet_thenItShowsWhatIsLeft() throws Exception {
        buy(Shop.CORNER_MARKET, "84.20");
        pay(anna, boris, "15.80");

        String html = sendAndFollow(budget("GROCERIES", "200"), anna);
        assertThat(html).contains("Your budget for groceries is €200.00 a month.", "Groceries", "€84.20", "€200.00",
                "€115.80 left").doesNotContain("Nearly used up", " over");

        html = sendAndFollow(budget("", "250,50"), anna);
        assertThat(html).contains("Your budget for everything is €250.50 a month.", "Everything", "€100.00", "€250.50",
                "€150.50 left");
        assertThat(html.indexOf(">Everything<")).as("the one for everything comes first")
                .isLessThan(html.indexOf(">Groceries<"));
        assertThat(html).contains(LocalDate.now().getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
    }

    @Test
    @DisplayName("The amounts are the ones on the analytics page")
    void whenThereAreAllKindsOfMovements_thenBudgetsAndAnalyticsAgree() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        Wallet dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD"));
        walletService.topUp(anna, dollars.getId(), new BigDecimal("50.00"));
        card = cardFrom(dollars);
        buy(Shop.CORNER_MARKET, "10.00");
        card = cardFrom(walletOf(anna));
        buy(Shop.CORNER_MARKET, "20.00");
        buy(Shop.CITY_TRAM, "2.00");
        pay(anna, boris, "7.00");
        forget();

        List<AmountShare> shown = analyticsService.summarise(anna.getId(), "anna2026", 30).getCategories();
        assertThat(shown).extracting(AmountShare::getName)
                .containsExactlyInAnyOrder("Groceries", "Transport", "Transfers", "Subscriptions");
        for (AmountShare category : shown) {
            send(budget(TransactionCategory.valueOf(category.getName().equals("Transfers") ? "TRANSFER"
                    : category.getName().equals("Subscriptions") ? "SUBSCRIPTION"
                    : category.getName().toUpperCase(Locale.ROOT)).name(), "100"), anna);
            assertThat(of(category.getName()).spent()).as(category.getName())
                    .isEqualByComparingTo(category.getAmount());
        }
        // $10.00 are €9.35
        assertThat(of("Groceries").spent()).isEqualByComparingTo("29.35");

        send(budget("", "100"), anna);
        assertThat(of("Everything").spent()).isEqualByComparingTo(
                analyticsService.summarise(anna.getId(), "anna2026", 30).getMoneyOut());
    }

    @Test
    @DisplayName("Money that stays with the same person, comes in or was never paid does not count")
    void whenNothingWasSpent_thenTheBudgetStaysFull() throws Exception {
        Pocket pocket = pocketService.create(anna, PocketRequest.builder().name("Holiday")
                .wallet(walletOf(anna).getId()).build());
        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("50.00"));
        pay(boris, anna, "5.00");
        buy(Shop.CORNER_MARKET, "9999.00");

        send(budget("", "100"), anna);

        assertThat(of("Everything").spent()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("A month begins on its first day, not thirty days ago")
    void whenSomethingWasBoughtLastMonth_thenItDoesNotCount() throws Exception {
        LocalDateTime firstMoment = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        Transaction before = buy(Shop.CORNER_MARKET, "40.00");
        before.setCreatedOn(firstMoment.minusSeconds(1));
        transactionService.upsert(before);
        Transaction first = buy(Shop.CORNER_MARKET, "3.00");
        first.setCreatedOn(firstMoment);
        transactionService.upsert(first);

        send(budget("GROCERIES", "100"), anna);

        assertThat(of("Groceries").spent()).isEqualByComparingTo("3.00");
    }

    @ParameterizedTest
    @CsvSource({
            "79.99, FINE, €20.01 left, Nearly used up",
            "80.00, CLOSE, Nearly used up, ' over'",
            "100.00, USED_UP, Used up, €0.00 left",
            "112.30, EXCEEDED, €12.30 over, -€12.30"
    })
    @DisplayName("It says when a budget is nearly used up, used up or exceeded")
    void whenABudgetGetsUsedUp_thenItSaysSo(String spent, BudgetState state, String said, String notSaid)
            throws Exception {
        send(budget("GROCERIES", "100"), anna);
        buy(Shop.CORNER_MARKET, spent);

        assertThat(of("Groceries").getState()).isEqualTo(state);
        String html = page("/budgets", anna);
        assertThat(html).contains(said).doesNotContain(notSaid);
    }

    /* --------------------------------------------------- setting and changing */

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "GROCERIES|''|Enter an amount",
            "GROCERIES|0|Enter an amount above zero",
            "GROCERIES|12.505|at most two decimals",
            "GROCERIES|lots|Enter an amount like 12.50",
            "YACHTS|100|Choose what the budget is for",
            "TOP_UP|100|Choose what the budget is for",
            "POCKET|100|Choose what the budget is for",
            "EXCHANGE|100|Choose what the budget is for"
    })
    void whenSomethingMakesNoSense_thenTheDialogOpensAgain(String category, String amount, String reason)
            throws Exception {
        String html = sendAndFollow(budget(category, amount), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(budgetService.getProgress(anna.getId())).isEmpty();
    }

    @Test
    @DisplayName("There is one budget for each category at most, and one for everything")
    void whenThereIsOneAlready_thenItCannotBeSetAgain() throws Exception {
        for (String category : List.of("GROCERIES", "")) {
            send(budget(category, "100"), anna);
            assertThat(sendAndFollow(budget(category, "50"), anna)).contains("You already have a budget for that");
        }

        assertThat(budgetService.getProgress(anna.getId())).extracting(BudgetProgress::limit)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("100"), new BigDecimal("100"));
        send(budget("GROCERIES", "70"), boris);
        assertThat(budgetService.getProgress(boris.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Only what has no budget yet and can cost money is offered")
    void whenABudgetIsSet_thenItsCategoryIsNoLongerOffered() throws Exception {
        assertThat(offered(anna)).contains("", "GROCERIES", "TRANSFER", "SUBSCRIPTION", "OTHER")
                .doesNotContain("TOP_UP", "EXCHANGE", "OWN_WALLETS", "POCKET");

        send(budget("GROCERIES", "100"), anna);
        assertThat(offered(anna)).contains("", "TRANSFER").doesNotContain("GROCERIES");
        send(budget("", "100"), anna);
        assertThat(offered(anna)).contains("TRANSFER").doesNotContain("", "GROCERIES");
    }

    private List<String> offered(User user) throws Exception {
        String html = page("/budgets", user);
        String dialog = html.substring(html.indexOf("id=\"new-budget\""));
        Matcher options = Pattern.compile("<option value=\"([^\"]*)\"").matcher(
                dialog.substring(0, dialog.indexOf("</select>")));
        return options.results().map(found -> found.group(1)).toList();
    }

    @Test
    void whenEverythingHasABudget_thenThereIsNothingLeftToSet() throws Exception {
        for (String category : offered(anna)) {
            send(budget(category, "100"), anna);
        }

        assertThat(page("/budgets", anna)).doesNotContain("id=\"new-budget\"", "data-open=\"new-budget\"");
    }

    @Test
    void whenABudgetIsChanged_thenOnlyItsAmountIsDifferent() throws Exception {
        buy(Shop.CORNER_MARKET, "30.00");
        send(budget("GROCERIES", "100"), anna);
        String path = "/budgets/" + of("Groceries").id();

        assertThat(page("/budgets", anna)).contains("value=\"100.00\"");
        assertThat(sendAndFollow(put(path).param("amount", "60"), anna))
                .contains("Your budget for groceries is €60.00 a month.", "€30.00 left");
        assertThat(sendAndFollow(put(path).param("amount", "-1"), anna))
                .contains("Enter an amount above zero", "data-open-now=\"true\"");
        assertThat(of("Groceries").limit()).isEqualByComparingTo("60.00");
    }

    @Test
    void whenABudgetIsRemoved_thenTheMovementsStay() throws Exception {
        buy(Shop.CORNER_MARKET, "30.00");
        send(budget("GROCERIES", "100"), anna);

        assertThat(sendAndFollow(delete("/budgets/" + of("Groceries").id()), anna))
                .contains("The budget for groceries is removed.", "No budgets yet");
        assertThat(page("/analytics", anna)).contains("Groceries", "€30.00");
    }

    @Test
    void whenABudgetBelongsToSomebodyElse_thenItDoesNotExist() throws Exception {
        send(budget("GROCERIES", "100"), anna);
        String path = "/budgets/" + of("Groceries").id();

        assertThat(send(put(path).param("amount", "1"), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(delete(path), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(page("/budgets", boris)).contains("No budgets yet");
        assertThat(of("Groceries").limit()).isEqualByComparingTo("100.00");
    }

    /* ------------------------------------------------------------- elsewhere */

    @Test
    @DisplayName("Home shows the three that need the most attention")
    void whenThereAreBudgets_thenHomeShowsThem() throws Exception {
        buy(Shop.CORNER_MARKET, "90.00");
        buy(Shop.CITY_TRAM, "5.00");
        for (String category : List.of("TRANSPORT", "HEALTH", "GROCERIES", "BILLS")) {
            send(budget(category, "100"), anna);
        }

        String html = page("/home", anna);
        String panel = html.substring(html.indexOf("href=\"/budgets\""));
        assertThat(panel).contains("Groceries", "Transport").contains("90%");
        assertThat(panel.indexOf("Groceries")).isLessThan(panel.indexOf("Transport"));
        assertThat(Pattern.compile("class=\"ranked-name\"").matcher(html).results().count()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/home", "/budgets"})
    void whenNothingWasSpentYet_thenThePagesStillRender(String path) throws Exception {
        send(budget("", "100"), anna);

        assertThat(page(path, anna)).contains("Everything", "€100.00");
    }
}
