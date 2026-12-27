package app.web;

import app.analytics.model.SpendingSummary;
import app.analytics.service.AnalyticsService;
import app.budget.service.BudgetService;
import app.exchange.CentralBankStub;
import app.exchange.DailyRatesUTest;
import app.exchange.model.RateAlert;
import app.exchange.service.ExchangeRates;
import app.exchange.service.RateAlertService;
import app.exchange.service.RateHistory;
import app.job.ExchangeRatesJob;
import app.report.service.ReportService;
import app.request.service.PaymentRequestService;
import app.subscription.model.SubscriptionType;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.AskRequest;
import app.web.dto.BudgetRequest;
import app.web.dto.TransferRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** With a server that answers in place of the European Central Bank. */
@TestPropertySource(properties = {
        "exchange.live=true",
        "spring.cloud.openfeign.client.config.european-central-bank.read-timeout=300",
        // Not the database of the other tests: their tables would be created anew while they need them
        "spring.datasource.url=jdbc:h2:mem:live;DB_CLOSE_DELAY=-1"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class LiveRatesTests extends SignedInPages {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");

    private static final Pattern RATES_DATE = Pattern.compile("name=\"ratesDate\" value=\"([^\"]+)\"");
    private static final Pattern CURRENT_LENGTH = Pattern.compile("aria-current=\"true\"[^>]*>(\\d+) days<");

    private static final CentralBankStub BANK = new CentralBankStub();

    /** The day of the latest rates. */
    private static LocalDate day = LocalDate.of(2026, 12, 24);

    @Autowired
    private ExchangeRates exchangeRates;

    @Autowired
    private RateHistory rateHistory;

    @Autowired
    private ExchangeRatesJob job;

    @Autowired
    private RateAlertService alertService;

    @Autowired
    private AnalyticsService analyticsService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private ReportService reportService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private ViewFormat format;

    @DynamicPropertySource
    static void useTheStub(DynamicPropertyRegistry properties) {
        properties.add("exchange.source", BANK::getUrl);
    }

    @AfterAll
    static void close() {
        BANK.close();
    }

    /** The application keeps them from one test to the next. */
    @BeforeEach
    void forgetEarlierRates() {
        BANK.publishRecent(null);
        rateHistory.replace(List.of());
    }

    /** The next day begins, on which one euro buys that many dollars. */
    private void publish(String dollars) {
        day = day.plusDays(1);
        BANK.publish(DailyRatesUTest.published(day, dollars));
        job.update();
    }

    /** On the Premium plan, with €20.00 in Vault Zero and $100.00 in Dollars. */
    private User registerWithDollars(String username) {
        User user = switchTo(SubscriptionType.PREMIUM, register(username));
        Wallet dollars = walletService.open(user, "Dollars", USD);
        walletService.topUp(user, dollars.getId(), new BigDecimal("100.00"));
        return reload(user);
    }

    private static Wallet dollarsOf(User user) {
        return user.getWallets().get(1);
    }

    private void assertBalances(User user, String euros, String dollars) {
        User now = reload(user);
        assertThat(walletOf(now).getBalance()).isEqualByComparingTo(euros);
        assertThat(dollarsOf(now).getBalance()).isEqualByComparingTo(dollars);
    }

    private static String ratesDateOn(String page) {
        Matcher field = RATES_DATE.matcher(page);
        assertThat(field.find()).as("The page says which rates it has used").isTrue();
        return field.group(1);
    }

    @Test
    @Order(1)
    @DisplayName("The application starts with the configured rates if the bank is out of order")
    void whenTheBankIsNotAvailableAtTheStart_thenTheConfiguredRatesApply() {
        assertThat(BANK.getRequests()).isPositive();
        assertThat(exchangeRates.getDate()).isEqualTo("2026-12-24");
        assertThat(exchangeRates.rate(EUR, USD)).isEqualByComparingTo("1.0695");
    }

    @Test
    void whenTheBankHasPublishedNewRates_thenThePagesUseThem() throws Exception {
        publish("1.25");

        User anna = registerWithDollars("anna2026");

        assertThat(page("/exchange?from=%s&to=%s&amount=10".formatted(
                walletOf(anna).getId(), dollarsOf(anna).getId()), anna))
                .contains("1 EUR = 1.25 USD", "European Central Bank rates of " + format.date(day));
    }

    @Test
    @Timeout(5)
    @DisplayName("A bank that never answers or sends something else holds nobody up and changes nothing")
    void whenTheBankHasProblems_thenTheRatesStay() {
        publish("1.25");

        BANK.stopAnswering();
        job.update();
        assertThat(exchangeRates.getDate()).isEqualTo(day);

        BANK.publish("<html><body>We are updating our website</body></html>");
        job.update();
        assertThat(exchangeRates.getDate()).isEqualTo(day);
        assertThat(exchangeRates.rate(EUR, USD)).isEqualByComparingTo("1.25");
    }

    /* ----------------------------------------------------- the last months */

    /** How many days back the chart goes on this page. */
    private static String lengthOn(String page) {
        Matcher link = CURRENT_LENGTH.matcher(page);
        assertThat(link.find()).as("The page says how long the chart is").isTrue();
        return link.group(1);
    }

    /** @param days maybe with an amount and how far the chart goes back */
    private static String exchange(Wallet from, Wallet to, String... days) {
        return "/exchange?from=%s&to=%s".formatted(from.getId(), to.getId()) + String.join("", days);
    }

    @Test
    @DisplayName("The page shows how the rate has moved, and whether today is a good day")
    void whenTheBankHasPublishedTheLastMonths_thenThePageShowsHowTheRateHasMoved() throws Exception {
        LocalDate today = day.plusDays(1);
        BANK.publishRecent(DailyRatesUTest.published(Map.of(today.minusDays(60), "1.5", today.minusDays(3), "1.2",
                today.minusDays(2), "1.1", today.minusDays(1), "1.3", today, "1.25")));
        publish("1.25");
        User anna = registerWithDollars("anna2026");

        String month = page(exchange(walletOf(anna), dollarsOf(anna)), anna);
        assertThat(month).contains("1 EUR in USD", "id=\"rate-shown\">1.25<", "M0.0 50.0 L33.33 100.0 L66.67 0.0 L100.0 25.0",
                "1 EUR buys more USD than on 2 of the 3 days before.",
                "Lowest, " + format.dayAndMonth(today.minusDays(2)), "Highest, " + format.dayAndMonth(today.minusDays(1)),
                "In 30 days", "+4.2%").doesNotContain("1.5<");
        assertThat(lengthOn(month)).isEqualTo("30");

        String quarter = page(exchange(walletOf(anna), dollarsOf(anna), "&days=90"), anna);
        assertThat(quarter).contains("1 EUR buys more USD than on 2 of the 4 days before.",
                "Highest, " + format.dayAndMonth(today.minusDays(60)), "In 90 days", "-16.7%");
        assertThat(lengthOn(quarter)).isEqualTo("90");
    }

    @ParameterizedTest
    @CsvSource({"1.3, buys more USD than on any of the 2 days before", "1.1, has not bought less USD in these 30 days"})
    @DisplayName("The best and the worst day are named as such")
    void whenTodayIsTheBestOrTheWorstDay_thenThePageSaysSo(String dollars, String says) throws Exception {
        LocalDate today = day.plusDays(1);
        BANK.publishRecent(DailyRatesUTest.published(Map.of(today.minusDays(2), "1.2", today.minusDays(1), "1.1")));
        publish(dollars);
        User anna = registerWithDollars("anna2026");

        assertThat(page(exchange(walletOf(anna), dollarsOf(anna)), anna)).contains("1 EUR " + says + ".");
    }

    @Test
    @DisplayName("Without the file of the last months only the chart is missing")
    void whenTheLastMonthsCannotBeLoaded_thenThePageWorksWithoutThem() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");

        assertThat(page(exchange(walletOf(anna), dollarsOf(anna), "&amount=10&days=90"), anna))
                .contains("1 EUR = 1.25 USD", "Exchange €10.00").doesNotContain("Show as a table");
    }

    @ParameterizedTest
    @ValueSource(strings = {"&days=30", "&days=31", "&days=", "&days=always", "&days=-90"})
    @DisplayName("There are two lengths to choose from. Anything else in the address is the shorter one")
    void whenTheLengthIsUnknown_thenItIsAMonth(String asked) throws Exception {
        BANK.publishRecent(DailyRatesUTest.published(Map.of(day, "1.2")));
        publish("1.25");
        User anna = registerWithDollars("anna2026");

        assertThat(lengthOn(page(exchange(walletOf(anna), dollarsOf(anna), asked), anna))).isEqualTo("30");
    }

    @Test
    @DisplayName("The chart stays as long as it was when an exchange is turned down")
    void whenTheFormHasAMistake_thenTheLengthStays() throws Exception {
        BANK.publishRecent(DailyRatesUTest.published(Map.of(day, "1.2")));
        publish("1.25");
        User anna = registerWithDollars("anna2026");

        String refused = send(post("/exchange").param("from", walletOf(anna).getId().toString())
                .param("to", dollarsOf(anna).getId().toString()).param("amount", "abc").param("days", "90"), anna)
                .getResponse().getContentAsString();

        assertThat(refused).contains("aria-invalid=\"true\"");
        assertThat(lengthOn(refused)).isEqualTo("90");
    }

    /* -------------------------------------------------------------- alerts */

    private static MockHttpServletRequestBuilder alert(Wallet from, Wallet to, String rate) {
        return post("/exchange/alerts").param("from", from.getId().toString()).param("to", to.getId().toString())
                .param("rate", rate);
    }

    private static int count(String text, String page) {
        return page.split(Pattern.quote(text), -1).length - 1;
    }

    @Test
    @DisplayName("Whoever waits for a rate is told once when it gets there, and no longer waits then")
    void whenTheRateGetsThere_thenWhoeverWaitedIsToldOnce() throws Exception {
        publish("1.07");
        User anna = registerWithDollars("anna2026");

        assertThat(sendAndFollow(alert(walletOf(anna), dollarsOf(anna), "1.10"), anna))
                .contains("You will be told when 1 EUR = 1.1 USD.", "When it rises, now 1.07");

        publish("1.0999");
        assertThat(page("/exchange", anna)).contains("When it rises, now 1.0999");
        assertThat(page("/notifications", anna)).doesNotContain("You wanted to know");

        publish("1.1");
        publish("1.2");
        publish("1.05");
        publish("1.2");
        String told = page("/notifications", anna);
        assertThat(told).contains("1 EUR is 1.1 USD now", "You wanted to know when it rises to 1.1.", "/exchange");
        assertThat(count("You wanted to know", told)).isEqualTo(1);
        assertThat(page("/exchange", anna)).doesNotContain("When it rises");
    }

    @Test
    @DisplayName("A rate can also be awaited from above, and it does not matter how far beyond it goes")
    void whenTheRateFalls_thenWhoeverWaitedForThatIsTold() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        send(alert(walletOf(anna), dollarsOf(anna), "1.2"), anna);
        assertThat(page("/exchange", anna)).contains("When it falls, now 1.25");

        publish("1.3");
        assertThat(page("/notifications", anna)).doesNotContain("You wanted to know");

        publish("1.1");
        assertThat(page("/notifications", anna)).contains("1 EUR is 1.1 USD now",
                "You wanted to know when it falls to 1.2.");
    }

    @ParameterizedTest
    @CsvSource({
            "'', Enter a rate",
            "0, Enter a rate above zero",
            "-1.1, Enter a rate above zero",
            "often, Enter a rate like 1.0695",
            "1.1000001, 'Enter a rate like 1.0695, with at most six decimals'",
            "1234567, 'Enter a rate like 1.0695, with at most six decimals'",
            "1.25, That is the rate right now",
            "1.250, That is the rate right now"
    })
    void whenTheRateMakesNoSense_thenTheFormSaysWhy(String rate, String reason) throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");

        assertThat(sendAndFollow(alert(walletOf(anna), dollarsOf(anna), rate), anna))
                .contains(reason + "<", "data-open-now=\"true\"", "value=\"" + rate + "\"")
                .doesNotContain("When it rises", "When it falls");
    }

    @Test
    @DisplayName("Of 0.93457944 euros the page shows 0.93458. Whoever types that means the rate they see")
    void whenTheRateIsTheOneOnThePage_thenThereIsNothingToWaitFor() throws Exception {
        publish("1.07");
        User anna = registerWithDollars("anna2026");
        assertThat(page(exchange(dollarsOf(anna), walletOf(anna)), anna)).contains("1 USD = 0.93458 EUR");

        assertThat(sendAndFollow(alert(dollarsOf(anna), walletOf(anna), "0.93458"), anna))
                .contains("That is the rate right now");
        assertThat(sendAndFollow(alert(dollarsOf(anna), walletOf(anna), "0.93459"), anna))
                .contains("You will be told when 1 USD = 0.93459 EUR.");
    }

    @Test
    void whenSomebodyAlreadyWaitsForThatRate_thenOnceIsEnough() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        send(alert(walletOf(anna), dollarsOf(anna), "1.3"), anna);

        assertThat(sendAndFollow(alert(walletOf(anna), dollarsOf(anna), "1,30"), anna))
                .contains("You will be told about this one already");
        assertThat(sendAndFollow(alert(dollarsOf(anna), walletOf(anna), "1.3"), anna))
                .contains("You will be told when 1 USD = 1.3 EUR.");
        assertThat(count("When it rises", page("/exchange", anna))).isEqualTo(2);
    }

    @Test
    void whenThereAreTenAlerts_thenOneHasToGoFirst() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        for (int alert = 1; alert <= 10; alert++) {
            send(alert(walletOf(anna), dollarsOf(anna), String.valueOf(1 + alert)), anna);
        }
        assertThat(count("When it rises", page("/exchange", anna))).isEqualTo(10);

        assertThat(sendAndFollow(alert(walletOf(anna), dollarsOf(anna), "20"), anna))
                .contains("You can have 10 alerts. Delete one of them first.");

        send(delete("/exchange/alerts/" + alertsOf(anna).get(0).getId()), anna);
        assertThat(sendAndFollow(alert(walletOf(anna), dollarsOf(anna), "20"), anna))
                .contains("You will be told when 1 EUR = 20 USD.");
    }

    @Test
    @DisplayName("Two wallets with the same currency have no rate to wait for")
    void whenNothingIsConverted_thenThereIsNoAlert() throws Exception {
        publish("1.25");
        assertThat(page("/exchange", registerWithDollars("boris99"))).contains("Add an alert");
        User anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        Wallet savings = walletService.open(anna, "Savings", EUR);
        anna = reload(anna);

        assertThat(page("/exchange", anna)).contains("Savings").doesNotContain("Add an alert", "Rate alerts");
        assertThat(sendAndFollow(alert(walletOf(anna), savings, "1.3"), anna))
                .contains("Choose two wallets with different currencies.");
        assertThat(sendAndFollow(post("/exchange/alerts").param("rate", "1.3"), anna))
                .contains("Choose two wallets first.");
        assertThat(alertsOf(anna)).isEmpty();
    }

    @Test
    void whenTheWalletIsSomebodyElses_thenThereIsNoAlert() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        User boris = register("boris99");

        assertThat(send(alert(walletOf(boris), dollarsOf(anna), "1.3"), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(alert(dollarsOf(anna), walletOf(boris), "1.3"), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(alertsOf(boris)).isEmpty();
    }

    @Test
    @DisplayName("An alert can be deleted by its owner. Doing it twice is no mistake")
    void whenAnAlertIsDeleted_thenNobodyIsTold() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        User boris = register("boris99");
        send(alert(walletOf(anna), dollarsOf(anna), "1.3"), anna);
        String address = "/exchange/alerts/" + alertsOf(anna).get(0).getId();

        send(delete(address), boris);
        assertThat(alertsOf(anna)).hasSize(1);

        String from = dollarsOf(anna).getId().toString();
        assertThat(sendAndFollow(delete(address).param("from", from), anna))
                .contains("The alert is deleted.", "1 USD = 0.8 EUR").doesNotContain("When it rises");
        assertThat(send(delete(address), anna).getResponse().getStatus()).isEqualTo(302);

        publish("1.4");
        assertThat(page("/notifications", anna)).doesNotContain("You wanted to know");
    }

    @Test
    @DisplayName("After an alert was added, refused or deleted the page shows the same currencies and the same chart")
    void whenAnAlertChanges_thenThePageStaysAsItWas() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        String page = exchange(dollarsOf(anna), walletOf(anna), "&days=90");

        assertThat(send(alert(dollarsOf(anna), walletOf(anna), "1.3").param("days", "90"), anna)
                .getResponse().getRedirectedUrl()).isEqualTo(page);
        assertThat(send(alert(dollarsOf(anna), walletOf(anna), "").param("days", "90"), anna)
                .getResponse().getRedirectedUrl()).isEqualTo(page);
        assertThat(send(delete("/exchange/alerts/" + alertsOf(anna).get(0).getId())
                .param("from", dollarsOf(anna).getId().toString()).param("to", walletOf(anna).getId().toString())
                .param("days", "90"), anna).getResponse().getRedirectedUrl()).isEqualTo(page);

        // The form and the two dialogs
        assertThat(count("name=\"days\" value=\"90\"", page(page, anna))).isEqualTo(3);
    }

    private List<RateAlert> alertsOf(User user) {
        return alertService.getAll(user.getId());
    }

    /* ------------------------------------------- payments between two rates */

    @Test
    @DisplayName("What came in and went out before keeps the value that it had then")
    void whenTheRatesChange_thenEarlierPaymentsKeepTheirValue() {
        publish("1.25");
        register("boris99");
        User anna = registerWithDollars("anna2026");
        budgetService.create(anna, BudgetRequest.builder().amount(new BigDecimal("100")).build());
        walletService.transfer(anna, TransferRequest.builder().walletId(dollarsOf(anna).getId())
                .recipientUsername("boris99").amount(new BigDecimal("50.00")).build());
        forget();
        BigDecimal paidByAll = reportService.create(LocalDate.now()).paid();

        publish("2");

        SpendingSummary summary = analyticsService.summarise(anna.getId(), "anna2026", 30);
        // €19.99 to pay for the plan, and $100.00 that were worth €80.00
        assertThat(summary.getMoneyIn()).isEqualByComparingTo("99.99");
        // The plan, and $50.00 that were worth €40.00
        assertThat(summary.getMoneyOut()).isEqualByComparingTo("59.99");
        assertThat(budgetService.getProgress(anna.getId()).get(0).spent()).isEqualByComparingTo("59.99");
        assertThat(reportService.create(LocalDate.now()).paid()).isEqualByComparingTo(paidByAll);
    }

    @Test
    @DisplayName("Nobody pays another price for a request than the page has said")
    void whenTheRatesChangeBeforeARequestIsPaid_thenTheNewPriceIsShownFirst() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        UUID request = borisAsks(anna, "10.00");
        String page = page("/requests", anna);
        assertThat(page).contains("you pay $12.50");

        publish("1.5");
        String refused = sendAndFollow(payment(request, dollarsOf(anna), ratesDateOn(page)), anna);

        assertThat(refused).contains("The exchange rate has changed. Check what you pay now.", "you pay $15.00",
                "data-open-now=\"true\"");
        assertBalances(anna, "20.00", "100.00");

        assertThat(sendAndFollow(payment(request, dollarsOf(anna), ratesDateOn(refused)), anna)).contains("-$15.00");
        assertBalances(anna, "20.00", "85.00");
    }

    @Test
    void whenNothingIsConverted_thenNewRatesDoNotMatter() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        UUID request = borisAsks(anna, "10.00");
        String page = page("/requests", anna);

        publish("1.5");

        assertThat(sendAndFollow(payment(request, walletOf(anna), ratesDateOn(page)), anna)).contains("-€10.00");
        assertBalances(anna, "10.00", "100.00");
    }

    private UUID borisAsks(User payer, String amount) {
        User boris = register("boris99");
        UUID id = requestService.ask(boris, AskRequest.builder().username(payer.getUsername())
                .amount(new BigDecimal(amount)).wallet(walletOf(boris).getId()).build()).getId();
        forget();
        return id;
    }

    private static MockHttpServletRequestBuilder payment(UUID request, Wallet from, String ratesDate) {
        return post("/requests/" + request + "/payment").param("wallet", from.getId().toString())
                .param("ratesDate", ratesDate);
    }

    @Test
    @DisplayName("The same goes for the price of a plan")
    void whenTheRatesChangeBeforeAPlanIsPaid_thenTheNewPriceIsShownFirst() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        String page = page("/subscriptions", anna);
        assertThat(page).contains("you pay $62.49");

        publish("1.5");
        MockHttpServletResponse refused = send(ultimate(dollarsOf(anna), ratesDateOn(page)), anna).getResponse();

        assertThat(refused.getStatus()).isEqualTo(200);
        assertThat(refused.getContentAsString())
                .contains("The exchange rate has changed. Check what you pay now.", "you pay $74.99");
        assertBalances(anna, "20.00", "100.00");

        String next = ratesDateOn(refused.getContentAsString());
        assertThat(sendAndFollow(ultimate(dollarsOf(anna), next), anna)).contains("-$74.99");
        assertBalances(anna, "20.00", "25.01");
    }

    @Test
    void whenAPlanIsPaidInEuros_thenNewRatesDoNotMatter() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("30.00"));
        String page = page("/subscriptions", reload(anna));

        publish("1.5");

        assertThat(sendAndFollow(ultimate(walletOf(anna), ratesDateOn(page)), anna)).contains("-€49.99");
        assertBalances(anna, "0.01", "100.00");
    }

    @Test
    void whenAPlanIsFree_thenNewRatesDoNotMatter() throws Exception {
        publish("1.25");
        User anna = registerWithDollars("anna2026");
        String page = page("/subscriptions", anna);

        publish("1.5");
        send(plan("DEFAULT", dollarsOf(anna), ratesDateOn(page)), anna);

        assertThat(reload(anna).getPlan()).isEqualTo(SubscriptionType.DEFAULT);
    }

    private static MockHttpServletRequestBuilder ultimate(Wallet from, String ratesDate) {
        return plan("ULTIMATE", from, ratesDate);
    }

    private static MockHttpServletRequestBuilder plan(String type, Wallet from, String ratesDate) {
        return post("/subscriptions").param("subscriptionType", type).param("period", "MONTHLY")
                .param("walletId", from.getId().toString()).param("ratesDate", ratesDate);
    }
}
