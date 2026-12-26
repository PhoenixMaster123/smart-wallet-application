package app.web;

import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The activity feed, its filters and its statement, and the form that sends money. */
public class TransactionPagesTests extends SignedInPages {

    private static final Currency EUR = Currency.getInstance("EUR");

    private static final Pattern TITLE = Pattern.compile("class=\"row-text\">\\s*<strong>([^<]*)</strong>");

    private static final Pattern DAY = Pattern.compile("<h2 class=\"day\">([^<]*)</h2>");

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private PlanRenewalService renewalService;

    private User anna;

    private User boris;

    private User clara;

    @BeforeEach
    void setUp() {
        clara = register("clara77");
        boris = register("boris99");
        anna = register("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("100"));
    }

    private Transaction pay(User from, User to, String amount, String note) {
        return walletService.transfer(from, TransferRequest.builder()
                .walletId(walletOf(from).getId()).recipientUsername(to.getUsername())
                .amount(new BigDecimal(amount)).note(note).build());
    }

    private void movedOn(LocalDateTime moment, Transaction transaction) {
        transaction.setCreatedOn(moment);
        transactionService.upsert(transaction);
    }

    private String activity(String query) throws Exception {
        forget();
        return page("/transactions" + query, anna);
    }

    private static List<String> all(Pattern pattern, String html) {
        return pattern.matcher(html).results().map(found -> found.group(1)).toList();
    }

    private static List<String> titles(String html) {
        return all(TITLE, html);
    }

    /* ---------------------------------------------------------------- feed */

    @Test
    @DisplayName("The feed is grouped by day, the newest first")
    void whenMovementsAreFromSeveralDays_thenEachDayHasItsHeading() throws Exception {
        LocalDate today = LocalDate.now();
        movedOn(today.minusDays(1).atTime(9, 30), pay(anna, boris, "1", null));
        movedOn(LocalDateTime.of(2024, 2, 29, 23, 59), pay(anna, clara, "2", null));

        String html = activity("");

        assertThat(all(DAY, html)).containsExactly("Today", "Yesterday", "29 February 2024");
        assertThat(titles(html)).containsExactly("Money added", "boris99", "clara77");
        assertThat(html).contains("Sent, 09:30", "3 transactions");
    }

    @Test
    void whenNothingEverMoved_thenThePageSaysWhatWillBeHere() throws Exception {
        forget();

        assertThat(page("/transactions", clara)).contains("No transactions yet").doesNotContain("Download");
    }

    @Test
    @DisplayName("Transactions of other people never show up, whatever is asked for")
    void whenOthersMoveMoney_thenItIsNotInTheFeed() throws Exception {
        pay(boris, clara, "3", "secret");

        assertThat(titles(activity(""))).containsExactly("Money added");
        assertThat(titles(activity("?q=secret"))).isEmpty();
        assertThat(titles(activity("?wallet=" + walletOf(boris).getId()))).isEmpty();
    }

    @Test
    @DisplayName("Long lists have pages, and their links keep the filter")
    void whenThereAreManyMovements_thenOlderOnesAreOnTheNextPage() throws Exception {
        for (int i = 1; i <= 26; i++) {
            Transaction coffee = transactionService.createNewTransaction(anna, walletOf(anna).getId().toString(), "SHOP",
                    BigDecimal.ONE, BigDecimal.TEN, walletOf(anna).getCurrency(), TransactionType.WITHDRAWAL,
                    TransactionStatus.SUCCEEDED, Purpose.of("Coffee " + i), null);
            movedOn(LocalDate.now().minusDays(1).atTime(12, 0).plusMinutes(i), coffee);
        }

        String first = activity("?type=WITHDRAWAL");
        String second = activity("?type=WITHDRAWAL&page=2");

        assertThat(titles(first)).hasSize(25).startsWith("Coffee 26").doesNotContain("Coffee 1");
        assertThat(first).contains("26 transactions", "href=\"/transactions?type=WITHDRAWAL&amp;page=2\"").doesNotContain("Newer");
        assertThat(titles(second)).containsExactly("Coffee 1");
        assertThat(second).contains("href=\"/transactions?type=WITHDRAWAL&amp;page=1\"").doesNotContain("Older");
    }

    @ParameterizedTest
    @ValueSource(strings = {"?page=0", "?page=-3", "?page=x", "?type=NONSENSE", "?wallet=1", "?period=", "?status="})
    void whenTheAddressMakesNoSense_thenTheFeedIsShownWithoutThatPart(String query) throws Exception {
        assertThat(titles(activity(query))).containsExactly("Money added");
    }

    /* ------------------------------------------------------------- filters */

    @ParameterizedTest
    @CsvSource({
            "boris,        boris99",
            "BORIS9,       boris99",
            "pizza,        boris99",
            "7.5,          boris99",
            "'7,50',       boris99",
            "8,            clara77",
            "'7.5 ',       boris99",
            "17.5,         ''",
            "top-up,       Money added",
            // What a row is called is not always what is stored
            "money ADDED,  Money added",
            "100,          Money added",
            // Letters that mean something to the database are only letters here
            "%,            ''",
            "_,            ''",
            "!,            clara77",
            // Her own name is in the description of every transfer
            "anna,         ''"
    })
    @DisplayName("The search looks at names, notes and amounts")
    void whenSearching_thenOnlyMatchesAreShown(String text, String expected) throws Exception {
        pay(anna, boris, "7.50", "Pizza night");
        pay(anna, clara, "8.25", "Thanks!");

        assertThat(titles(search(text))).isEqualTo(expected.isEmpty() ? List.of() : List.of(expected));
    }

    private String search(String text) throws Exception {
        forget();
        return mockMvc.perform(get("/transactions").param("q", text).with(user(as(anna, UserRole.USER))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void whenSearchingForAPlan_thenItsPaymentIsFoundByTheNameOnThePage() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);

        assertThat(titles(search("premium plan"))).containsExactly("Premium plan");
        assertThat(titles(search("plan payment"))).containsExactly("Premium plan");
        assertThat(titles(search("ultimate plan"))).isEmpty();
    }

    @Test
    void whenAPlanIsPaidAgain_thenBothPaymentsAreFound() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        Subscription plan = anna.getSubscriptions().get(0);
        LocalDate day = plan.getExpiryOn().toLocalDate();
        renewalService.bringUpToDate(plan.getId(), day.minusDays(3));
        renewalService.bringUpToDate(plan.getId(), day);

        assertThat(titles(search("premium plan"))).containsExactly("Premium plan", "Premium plan");
        assertThat(titles(search("plan payment"))).hasSize(2);
        assertThat(titles(search("ultimate plan"))).isEmpty();
    }

    @Test
    @DisplayName("A note that ends like the name of a plan does not make a payment one for a plan")
    void whenSomethingElseEndsLikeAPlan_thenItIsNotFoundAsOne() throws Exception {
        transactionService.createNewTransaction(anna, walletOf(anna).getId().toString(), "SMART WALLET PLATFORM",
                BigDecimal.ONE, BigDecimal.TEN, walletOf(anna).getCurrency(), TransactionType.WITHDRAWAL,
                TransactionStatus.SUCCEEDED, new Purpose("Petrol PREMIUM", TransactionCategory.TRANSPORT,
                        "Corner Garage", null, null, null, null), null);

        assertThat(titles(search("premium plan"))).isEmpty();
    }

    @Test
    @DisplayName("Movements from before names were stored are found by their description")
    void whenATransferIsOld_thenItIsStillFoundAndNamed() throws Exception {
        transactionService.createNewTransaction(anna, walletOf(anna).getId().toString(), "SMART WALLET PLATFORM",
                BigDecimal.ONE, BigDecimal.TEN, walletOf(anna).getCurrency(), TransactionType.WITHDRAWAL,
                TransactionStatus.SUCCEEDED, Purpose.of("Transfer anna2026 <> dimitar (1.00 EUR)"), null);

        assertThat(titles(activity("?q=dimi"))).containsExactly("dimitar");
    }

    @Test
    void whenFilteringByDirectionAndStatus_thenOnlyThoseAreShown() throws Exception {
        pay(anna, boris, "5", null);
        pay(anna, clara, "5000", null);
        pay(boris, anna, "2", null);

        assertThat(titles(activity("?type=DEPOSIT"))).containsExactly("boris99", "Money added");
        assertThat(titles(activity("?type=WITHDRAWAL"))).containsExactly("clara77", "boris99");
        assertThat(titles(activity("?status=FAILED"))).containsExactly("clara77");
        assertThat(titles(activity("?type=WITHDRAWAL&status=SUCCEEDED"))).containsExactly("boris99");
    }

    @Test
    void whenFilteringByWallet_thenOnlyItsOwnMovementsAreShown() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        Wallet savings = walletService.open(anna, "Savings", EUR);
        walletService.topUp(anna, savings.getId(), new BigDecimal("33"));

        String html = activity("?wallet=" + savings.getId());

        assertThat(titles(html)).containsExactly("Money added");
        assertThat(html).contains("+€33.00", "1 transaction<");
        assertThat(titles(activity("?wallet=" + walletOf(anna).getId()))).hasSize(3);
    }

    @Test
    void whenFilteringByPeriod_thenOlderMovementsAreLeftOut() throws Exception {
        LocalDate today = LocalDate.now();
        movedOn(today.withDayOfMonth(1).minusDays(1).atTime(23, 59), pay(anna, boris, "1", null));
        movedOn(today.minusYears(3).atTime(12, 0), pay(anna, clara, "2", null));

        assertThat(titles(activity("?period=THIS_MONTH"))).containsExactly("Money added");
        assertThat(titles(activity("?period=LAST_MONTH"))).containsExactly("boris99");
        assertThat(titles(activity("?period=DAYS_90"))).containsExactly("Money added", "boris99");
    }

    @Test
    @DisplayName("Each choice keeps what else is chosen, and so does a new search")
    void whenSomethingIsFiltered_thenTheLinksKeepIt() throws Exception {
        String html = activity("?q=money&type=DEPOSIT&period=DAYS_90");

        assertThat(titles(html)).containsExactly("Money added");
        assertThat(html).contains(
                "href=\"/transactions?q=money&amp;period=DAYS_90\"",
                "href=\"/transactions?q=money&amp;type=DEPOSIT&amp;status=FAILED&amp;period=DAYS_90\"",
                "href=\"/transactions/statement?q=money&amp;type=DEPOSIT&amp;period=DAYS_90\"",
                "value=\"money\"", "name=\"type\" value=\"DEPOSIT\"", "name=\"period\" value=\"DAYS_90\"",
                "Last 90 days", "Clear");
    }

    @Test
    void whenNothingMatches_thenThePageOffersToClearTheFilter() throws Exception {
        String html = search("<b>nobody</b>");

        assertThat(html).contains("Nothing matches", "&lt;b&gt;nobody&lt;/b&gt;", "href=\"/transactions\"")
                .doesNotContain("<b>nobody", "No transactions yet", "Download");
    }

    /* ----------------------------------------------------------- statement */

    @Test
    @DisplayName("The statement has the filtered movements, all of them, and none of anybody else")
    void whenTheStatementIsDownloaded_thenItRespectsTheFilter() throws Exception {
        pay(anna, boris, "7.50", "=HYPERLINK(\"http://example.com\")");
        pay(boris, clara, "1", "secret");
        forget();

        MockHttpServletResponse response = mockMvc.perform(get("/transactions/statement?type=WITHDRAWAL")
                        .with(user(as(anna, UserRole.USER))))
                .andExpect(status().isOk()).andReturn().getResponse();
        String file = response.getContentAsString(StandardCharsets.UTF_8);

        assertThat(response.getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(response.getHeader("Content-Disposition"))
                .isEqualTo("attachment; filename=\"smart-wallet-" + LocalDate.now() + ".csv\"");
        // Without this mark, Excel reads every letter outside ASCII wrongly
        assertThat(file).startsWith("\uFEFFDate,");
        assertThat(file.lines()).hasSize(2);
        assertThat(file).contains("\"boris99\",\"Sent\",\"'=HYPERLINK(\"\"http://example.com\"\")\",-7.50,EUR,Completed,",
                "\"Vault Zero\"");
    }

    /* ------------------------------------------------------------- details */

    @Test
    @DisplayName("Both sides see the note, and only the owner sees a transaction")
    void whenATransactionIsOpened_thenOnlyItsOwnerSeesIt() throws Exception {
        Transaction sent = pay(anna, boris, "7.50", "  Pizza night  ");
        Transaction received = transactionService.getLatestByUserId(boris.getId(), 1).get(0);
        forget();

        assertThat(page("/transactions/" + sent.getId(), anna)).contains("Pizza night", "Vault Zero", "€112.50");
        assertThat(page("/transactions/" + received.getId(), boris)).contains("Pizza night", "anna2026", "€27.50");
        mockMvc.perform(get("/transactions/" + sent.getId()).with(user(as(boris, UserRole.USER))))
                .andExpect(status().isNotFound());
    }

    /* ---------------------------------------------------------- send money */

    private MockHttpServletRequestBuilder transfer(String recipient, String amount) {
        return post("/transfers").param("walletId", walletOf(anna).getId().toString())
                .param("recipientUsername", recipient).param("amount", amount);
    }

    private String refused(MockHttpServletRequestBuilder form) throws Exception {
        forget();
        String html = mockMvc.perform(form.with(user(as(anna, UserRole.USER)))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        forget();
        assertThat(walletOf(userService.getById(anna.getId())).getBalance()).isEqualByComparingTo("120");
        return html;
    }

    @Test
    @DisplayName("A recipient who does not exist is a message at the field, not a server error")
    void whenTheRecipientIsUnknown_thenTheFormSaysSo() throws Exception {
        assertThat(refused(transfer("nobody77", "5"))).contains("Nobody here is called nobody77", "value=\"nobody77\"", "value=\"5\"");
    }

    @Test
    void whenSendingToOneself_thenTheFormSaysSo() throws Exception {
        assertThat(refused(transfer(" anna2026 ", "5"))).contains("This is your own username");
    }

    @Test
    void whenTheRecipientCannotReceiveMoney_thenTheFormSaysSo() throws Exception {
        walletService.setFrozen(boris, walletOf(boris).getId(), true);

        assertThat(refused(transfer("boris99", "5"))).contains("boris99 cannot receive money at the moment");
    }

    @Test
    void whenTheNoteIsTooLong_thenTheFormSaysSo() throws Exception {
        assertThat(refused(transfer("boris99", "5").param("note", "x".repeat(141)))).contains("Use at most 140 characters");
        assertThat(refused(transfer("boris99", "5").param("note", "Lunch\n=1+1"))).contains("Write the note on one line");
    }

    @Test
    @DisplayName("The people paid lately are offered once each, the latest first")
    void whenMoneyWasSentBefore_thenThosePeopleAreSuggested() throws Exception {
        pay(anna, clara, "1", null);
        pay(anna, boris, "1", null);
        pay(anna, boris, "2", null);
        pay(boris, anna, "1", null);
        forget();

        List<String> suggested = Pattern.compile("data-fill=\"recipientUsername\" value=\"([^\"]*)\"")
                .matcher(page("/transfers", anna)).results().map((MatchResult found) -> found.group(1)).toList();

        assertThat(suggested).containsExactly("boris99", "clara77");
        assertThat(page("/transfers", clara)).doesNotContain("data-fill=\"recipientUsername\"");
    }

    @Test
    @DisplayName("Trying again starts with what was typed before")
    void whenATransferIsRepeated_thenTheFormIsFilledIn() throws Exception {
        Transaction failed = pay(anna, boris, "5000.5", "Car");
        forget();

        assertThat(page("/transactions/" + failed.getId(), anna)).contains("href=\"/transfers?again=" + failed.getId() + "\"");
        assertThat(page("/transfers?again=" + failed.getId(), anna))
                .contains("value=\"boris99\"", "value=\"5000.50\"", "value=\"Car\"");
        mockMvc.perform(get("/transfers?again=" + failed.getId()).with(user(as(boris, UserRole.USER))))
                .andExpect(status().isNotFound());
    }

    @Test
    void whenAnsweringATransfer_thenOnlyTheNameIsFilledIn() throws Exception {
        pay(boris, anna, "3", "Tickets");
        Transaction received = transactionService.getLatestByUserId(anna.getId(), 1).get(0);
        forget();

        assertThat(page("/transfers?again=" + received.getId(), anna))
                .contains("value=\"boris99\"").doesNotContain("value=\"3.00\"", "value=\"Tickets\"");
    }
}
