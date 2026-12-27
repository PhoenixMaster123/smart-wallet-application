package app.web;

import app.analytics.model.MonthlyStatement;
import app.analytics.service.CategoryService;
import app.analytics.service.StatementService;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.EditProfileRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a wallet held, got and spent in one month, as a page for paper. */
public class MonthlyStatementTests extends SignedInPages {

    private static final YearMonth THIS_MONTH = YearMonth.now();
    private static final YearMonth LAST_MONTH = THIS_MONTH.minusMonths(1);
    private static final YearMonth FIRST_MONTH = THIS_MONTH.minusMonths(2);

    private static final Purpose TOP_UP = Purpose.builder()
            .description("Top-up").category(TransactionCategory.TOP_UP).build();

    @Autowired
    private StatementService statementService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    /** Has a wallet since the 5th of the first month, with €20.00 in it from the start. */
    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
        walletOf(anna).setCreatedOn(FIRST_MONTH.atDay(5).atTime(9, 0));
        anna = reload(anna);
    }

    private static UUID vault(User owner) {
        return walletOf(owner).getId();
    }

    private Transaction came(String amount, LocalDateTime moment) {
        return at(moment, walletService.credit(anna, vault(anna), new BigDecimal(amount), TOP_UP));
    }

    private Transaction left(String amount, LocalDateTime moment) {
        return at(moment, walletService.charge(anna, vault(anna), new BigDecimal(amount), Purpose.of("Rent")));
    }

    private Transaction at(LocalDateTime moment, Transaction movement) {
        movement.setCreatedOn(moment);
        return transactionService.upsert(movement);
    }

    /** Something in every month, also in the first and in the last moment of one. */
    private void fillThreeMonths() {
        came("100.00", FIRST_MONTH.atDay(10).atTime(12, 0));
        came("30.00", LAST_MONTH.atDay(1).atStartOfDay());
        left("50.00", LAST_MONTH.atEndOfMonth().atTime(LocalTime.of(23, 59, 59, 999_999_000)));
        left("12.50", THIS_MONTH.atDay(1).atStartOfDay());
        came("7.25", LocalDateTime.now());
    }

    private MonthlyStatement of(YearMonth month) {
        forget();
        return statementService.getFor(anna, vault(anna), month);
    }

    /** On one line, because a tag can go on in the next one. */
    private String pageOf(String query) throws Exception {
        forget();
        return page("/wallets/" + vault(anna) + "/statement" + query, anna).replaceAll("\\s+", " ");
    }

    private static String nameOf(YearMonth month) {
        return month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
    }

    private static List<String> found(String pattern, String html) {
        return Pattern.compile(pattern).matcher(html).results().map((MatchResult match) -> match.group(1)).toList();
    }

    /* ------------------------------------------------------- the figures */

    @Test
    @DisplayName("What was there at the beginning, what came and what went make up what is there at the end")
    void whenMoneyCameAndWent_thenItAddsUp() {
        fillThreeMonths();

        MonthlyStatement statement = of(LAST_MONTH);

        assertThat(statement.opening()).isEqualByComparingTo("120.00");
        assertThat(statement.moneyIn()).isEqualByComparingTo("30.00");
        assertThat(statement.moneyOut()).isEqualByComparingTo("50.00");
        assertThat(statement.closing()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("This month ends with what is in the wallet now")
    void whenTheMonthIsNotOver_thenItEndsToday() {
        fillThreeMonths();

        MonthlyStatement statement = of(THIS_MONTH);

        assertThat(statement.opening()).isEqualByComparingTo("100.00");
        assertThat(statement.closing()).isEqualByComparingTo("94.75")
                .isEqualByComparingTo(walletOf(reload(anna)).getBalance());
        assertThat(statement.from()).isEqualTo(THIS_MONTH.atDay(1));
        assertThat(statement.to()).isEqualTo(LocalDate.now());
    }

    @Test
    @DisplayName("The first month begins with the day on which the wallet was opened, and what was in it then")
    void whenTheWalletWasOpenedInThatMonth_thenItBeginsThere() {
        fillThreeMonths();

        MonthlyStatement statement = of(FIRST_MONTH);

        assertThat(statement.from()).isEqualTo(FIRST_MONTH.atDay(5));
        assertThat(statement.to()).isEqualTo(FIRST_MONTH.atEndOfMonth());
        assertThat(statement.opening()).isEqualByComparingTo("20.00");
        assertThat(statement.closing()).isEqualByComparingTo("120.00");
    }

    @Test
    @DisplayName("After every movement it says what was left then, the oldest first")
    void whenThereAreMovements_thenEachHasItsBalance() {
        came("7.25", LAST_MONTH.atDay(20).atTime(8, 0));
        left("5.00", LAST_MONTH.atDay(3).atTime(8, 0));
        came("1.00", LAST_MONTH.atDay(20).atTime(7, 59));

        MonthlyStatement statement = of(LAST_MONTH);

        assertThat(statement.movements()).extracting(movement -> movement.getAmount().toPlainString())
                .containsExactly("5.00", "1.00", "7.25");
        assertThat(statement.balances()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("15.00"), new BigDecimal("16.00"), new BigDecimal("23.25"));
    }

    @Test
    @DisplayName("Nothing moved before the last month and nothing since, so all of them hold the same")
    void whenNothingMoved_thenTheBalanceStays() throws Exception {
        MonthlyStatement statement = of(LAST_MONTH);

        assertThat(statement.movements()).isEmpty();
        assertThat(statement.opening()).isEqualByComparingTo("20.00");
        assertThat(statement.closing()).isEqualByComparingTo("20.00");
        assertThat(pageOf("?month=" + LAST_MONTH)).contains("Nothing moved in this wallet in " + nameOf(LAST_MONTH))
                .doesNotContain("<table");
    }

    @Test
    @DisplayName("A declined payment moved nothing")
    void whenAPaymentWasDeclined_thenItIsNotOnIt() throws Exception {
        assertThat(left("9000", LocalDateTime.now()).getStatus()).isEqualTo(TransactionStatus.FAILED);
        walletService.decline(anna, vault(anna), new BigDecimal("3.00"), Purpose.of("Rent"), "Over the limit");
        came("5.00", LocalDateTime.now());

        MonthlyStatement statement = of(THIS_MONTH);

        assertThat(statement.movements()).extracting(Transaction::getStatus)
                .containsExactly(TransactionStatus.SUCCEEDED);
        assertThat(statement.moneyOut()).isEqualByComparingTo("0");
        assertThat(pageOf("")).doesNotContain("9,000", "3.00", "Not enough funds");
    }

    @Test
    @DisplayName("What is put into a pocket leaves the wallet")
    void whenMoneyGoesIntoAPocket_thenItIsOnTheStatement() throws Exception {
        Pocket holiday = pocketService.create(anna, PocketRequest.builder()
                .name("Holiday").wallet(vault(anna)).build());
        pocketService.moveIn(anna, holiday.getId(), new BigDecimal("8.00"));
        pocketService.takeOut(anna, holiday.getId(), new BigDecimal("3.00"));

        MonthlyStatement statement = of(THIS_MONTH);

        assertThat(statement.moneyOut()).isEqualByComparingTo("8.00");
        assertThat(statement.moneyIn()).isEqualByComparingTo("3.00");
        assertThat(statement.closing()).isEqualByComparingTo("15.00");
        assertThat(pageOf("")).contains("To Holiday", "From Holiday");
    }

    /* ------------------------------------------------- one of several wallets */

    @Test
    @DisplayName("Every wallet has its own statement, in its own currency")
    void whenThereAreTwoWallets_thenEachShowsItsOwn() throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);
        Wallet dollars = walletService.open(anna, "New York", Currency.getInstance("USD"));
        walletService.credit(anna, dollars.getId(), new BigDecimal("75.00"), TOP_UP);
        forget();

        String html = page("/wallets/" + dollars.getId() + "/statement", anna);

        assertThat(html).contains("New York", "US Dollar (USD)", "+$75.00", "$75.00").doesNotContain("€");
        assertThat(pageOf("")).contains("Vault Zero, Euro (EUR)").doesNotContain("$75.00");
    }

    @Test
    @DisplayName("The other wallets are one step away, in the same month")
    void whenThereAreTwoWallets_thenThereIsAMenu() throws Exception {
        assertThat(pageOf("")).doesNotContain("New York");
        anna = switchTo(SubscriptionType.ULTIMATE, anna);
        Wallet dollars = walletService.open(anna, "New York", Currency.getInstance("USD"));

        assertThat(pageOf("?month=" + LAST_MONTH))
                .contains("href=\"/wallets/%s/statement?month=%s\"".formatted(dollars.getId(), LAST_MONTH))
                .contains("href=\"/wallets/%s/statement?month=%s\" aria-current=\"true\""
                        .formatted(vault(anna), LAST_MONTH));
    }

    @Test
    void whenTheWalletIsSomebodyElses_thenItIsNotFound() throws Exception {
        for (UUID id : List.of(vault(boris), UUID.randomUUID())) {
            mockMvc.perform(get("/wallets/{id}/statement", id).with(user(as(anna, UserRole.USER))))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("A frozen wallet still has its past")
    void whenTheWalletIsFrozen_thenTheStatementIsThere() throws Exception {
        fillThreeMonths();
        walletService.setFrozen(anna, vault(anna), true);

        assertThat(pageOf("")).contains("€94.75");
    }

    /* ----------------------------------------------------------- the month */

    @Test
    @DisplayName("There is a statement for every month since the wallet was opened, the latest first")
    void whenTheWalletIsMonthsOld_thenAllOfThemCanBeChosen() throws Exception {
        String html = pageOf("?month=" + LAST_MONTH);

        assertThat(found("statement\\?month=([0-9-]+)\"", html)).containsExactly(
                THIS_MONTH.toString(), LAST_MONTH.toString(), FIRST_MONTH.toString());
        assertThat(found("statement\\?month=([0-9-]+)\" aria-current=\"true\"", html))
                .containsExactly(LAST_MONTH.toString());
        assertThat(html).contains("Statement for " + nameOf(LAST_MONTH));
    }

    @Test
    @DisplayName("A new wallet has only this month, so there is nothing to choose")
    void whenTheWalletIsNew_thenThereIsNoMenu() throws Exception {
        String html = page("/wallets/" + vault(boris) + "/statement", boris);

        assertThat(html).contains("Statement for " + nameOf(THIS_MONTH)).doesNotContain("statement?month=");
    }

    @ParameterizedTest(name = "month \"{0}\"")
    @ValueSource(strings = {"", "NONSENSE", "2026-13", "2026-1", "2999-01", "+999999999-12"})
    void whenTheMonthIsNoneOrStillToCome_thenItIsThisOne(String month) throws Exception {
        assertThat(pageOf("?month=" + month)).contains("Statement for " + nameOf(THIS_MONTH));
    }

    @ParameterizedTest(name = "month \"{0}\"")
    @ValueSource(strings = {"1999-12", "0001-01", "-0001-01"})
    void whenTheMonthIsBeforeTheWallet_thenItIsTheFirstOne(String month) throws Exception {
        assertThat(pageOf("?month=" + month)).contains("Statement for " + nameOf(FIRST_MONTH));
    }

    /* ----------------------------------------------------------- the page */

    @Test
    @DisplayName("The page has everything that somebody else needs to read it")
    void whenThePageIsOpened_thenItSaysWhoseItIsAndWhatMoved() throws Exception {
        userService.updateProfile(EditProfileRequest.builder()
                .firstName("Anna").lastName("Ivanova").email("anna@example.com").profilePicture("").build(),
                anna.getId());
        fillThreeMonths();

        String html = pageOf("?month=" + LAST_MONTH);

        assertThat(html).contains("Anna Ivanova", "anna2026", "Vault Zero, Euro (EUR)",
                "1 to %d %s".formatted(LAST_MONTH.lengthOfMonth(), nameOf(LAST_MONTH)));
        assertThat(found("<dd class=\"num\">([^<]+)</dd>", html))
                .containsExactly("€120.00", "€30.00", "€50.00", "€100.00");
        assertThat(found("role=\"cell\" class=\"num[^\"]*\">([^<]+)</td>", html))
                .containsExactly("+€30.00", "€150.00", "-€50.00", "€100.00");
        assertThat(html).contains("data-print", "The money in this app is made up");
    }

    @Test
    @DisplayName("The name of the page is the one the browser suggests for the file")
    void whenItIsSavedAsAFile_thenItsNameTellsThemApart() throws Exception {
        assertThat(pageOf("?month=" + LAST_MONTH))
                .contains("<title>Statement, Vault Zero, %s - Smart Wallet</title>".formatted(nameOf(LAST_MONTH)))
                .contains("<h1>Statement</h1>");
    }

    @Test
    @DisplayName("How somebody sorts their spending is nobody else's business. The card is on it instead")
    void whenAShopWasPaid_thenTheCardIsOnItAndNotTheCategory() throws Exception {
        Card card = cardService.create(anna, CardRequest.builder()
                .name("Everyday").wallet(vault(anna)).colour(CardColour.IRIS).build());
        Transaction shopping = cardService.pay(anna, card.getId(), Shop.CORNER_MARKET, new BigDecimal("4.20"));
        Transaction rent = walletService.transfer(anna, TransferRequest.builder().walletId(vault(anna))
                .recipientUsername("boris99").amount(new BigDecimal("6.00")).note("<b>May</b>").build());
        categoryService.change(anna, shopping.getId(), TransactionCategory.HEALTH);
        categoryService.change(anna, rent.getId(), TransactionCategory.BILLS);

        assertThat(pageOf("")).contains("Corner Market", "Everyday •• " + card.getLastFour(),
                        "boris99", "Sent “&lt;b&gt;May&lt;/b&gt;”")
                .doesNotContain("Groceries", "Health", "Bills");
    }

    @Test
    @DisplayName("The menu of every wallet leads to it, also if the wallet is frozen")
    void whenTheWalletsAreOpened_thenEachLeadsToItsStatement() throws Exception {
        String link = "href=\"/wallets/%s/statement\"".formatted(vault(anna));

        assertThat(page("/wallets", anna)).contains(link);

        walletService.setFrozen(anna, vault(anna), true);
        forget();
        assertThat(page("/wallets", anna)).contains(link);
    }
}
