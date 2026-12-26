package app.web;

import app.analytics.model.SpendingSummary;
import app.analytics.service.AnalyticsService;
import app.budget.service.BudgetService;
import app.exchange.CentralBankStub;
import app.exchange.DailyRatesUTest;
import app.exchange.service.ExchangeRates;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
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

    private static final CentralBankStub BANK = new CentralBankStub();

    /** The day of the latest rates. */
    private static LocalDate day = LocalDate.of(2026, 12, 24);

    @Autowired
    private ExchangeRates exchangeRates;

    @Autowired
    private ExchangeRatesJob job;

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
