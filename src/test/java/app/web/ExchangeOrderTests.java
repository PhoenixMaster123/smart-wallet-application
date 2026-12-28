package app.web;

import app.exchange.DailyRatesUTest;
import app.exchange.client.EuropeanCentralBankClient;
import app.exchange.model.ExchangeOrder;
import app.exchange.service.ExchangeOrderService;
import app.job.ExchangeRatesJob;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Exchanges that wait for a better rate. Anna has €20.00 in Vault Zero, $100.00 in Dollars and the Premium plan. */
@TestPropertySource(properties = {
        "exchange.live=true",
        // Not the database of the other tests: their tables would be created anew while they need them
        "spring.datasource.url=jdbc:h2:mem:orders;DB_CLOSE_DELAY=-1"
})
public class ExchangeOrderTests extends SignedInPages {

    private static final Currency USD = Currency.getInstance("USD");

    /** The day of the latest rates. The application keeps them from one test to the next. */
    private static LocalDate day = LocalDate.of(2026, 12, 24);

    @MockitoBean
    private EuropeanCentralBankClient centralBank;

    @Autowired
    private ExchangeRatesJob job;

    @Autowired
    private ExchangeOrderService orderService;

    @Autowired
    private TransactionService transactionService;

    private User anna;

    private Wallet euros;

    private Wallet dollars;

    @BeforeEach
    void setUp() {
        publish("1.25");
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        walletService.topUp(anna, walletService.open(anna, "Dollars", USD).getId(), new BigDecimal("100.00"));
        anna = reload(anna);
        euros = walletOf(anna);
        dollars = anna.getWallets().get(1);
    }

    /** The next day begins, on which one euro buys that many dollars. */
    private void publish(String dollars) {
        day = day.plusDays(1);
        when(centralBank.getDailyRates()).thenReturn(
                DailyRatesUTest.published(day, dollars).getBytes(StandardCharsets.UTF_8));
        job.update();
    }

    private static MockHttpServletRequestBuilder order(Wallet from, Wallet to, String amount, String rate) {
        return post("/exchange/orders").param("from", from.getId().toString()).param("to", to.getId().toString())
                .param("amount", amount).param("rate", rate);
    }

    private static String exchange(Wallet from, Wallet to, String... more) {
        return "/exchange?from=%s&to=%s".formatted(from.getId(), to.getId()) + String.join("", more);
    }

    private List<ExchangeOrder> waiting() {
        return orderService.getWaiting(anna.getId());
    }

    private void assertBalances(String inEuros, String inDollars) {
        User now = reload(anna);
        assertThat(walletOf(now).getBalance()).isEqualByComparingTo(inEuros);
        assertThat(now.getWallets().get(1).getBalance()).isEqualByComparingTo(inDollars);
    }

    private Transaction latest() {
        return transactionService.getLatestByUserId(anna.getId(), 1).get(0);
    }

    private static int count(String text, String page) {
        return page.split(Pattern.quote(text), -1).length - 1;
    }

    @Test
    @DisplayName("The money is exchanged at the first rate that is good enough, and never a second time")
    void whenTheRateIsGoodEnough_thenTheMoneyIsExchangedOnce() throws Exception {
        assertThat(sendAndFollow(order(euros, dollars, "10", "1.30"), anna)).contains(
                "€10.00 will be exchanged when 1 EUR = 1.3 USD.", "€10.00 to Dollars", "When 1 EUR = 1.3 USD, now 1.25");
        assertBalances("20.00", "100.00");

        publish("1.2999");
        assertBalances("20.00", "100.00");
        assertThat(page("/exchange", anna)).contains("When 1 EUR = 1.3 USD, now 1.2999");

        // Better than what was asked for, less the fee of 0.5%: €9.95 at 1.32
        publish("1.32");
        assertBalances("10.00", "113.13");
        assertThat(page("/exchange", anna)).doesNotContain("€10.00 to Dollars");
        assertThat(page("/transactions", anna)).contains("To Dollars", "From Vault Zero");

        publish("1.2");
        publish("1.4");
        assertBalances("10.00", "113.13");
    }

    @Test
    @DisplayName("Somebody who gives dollars waits for the dollar to rise, which is when the euro falls")
    void whenMoneyGoesTheOtherWay_thenItsOwnRateCounts() throws Exception {
        send(order(dollars, euros, "50", "0.9"), anna);

        publish("1.3");
        assertBalances("20.00", "100.00");

        // One dollar buys 0.90909 euros now: $49.75 of them
        publish("1.1");
        assertBalances("65.22", "50.00");
    }

    @Test
    @DisplayName("The money stays in the wallet and can be spent, and the page says that it does")
    void whenTheMoneyIsNotThereAnyMore_thenNothingIsExchanged_andItIsOver() throws Exception {
        assertThat(page(exchange(euros, dollars), anna)).contains("Until then it stays in Vault Zero");
        send(order(euros, dollars, "10", "1.3"), anna);
        assertThat(page("/exchange", anna)).doesNotContain("There is not enough in Vault Zero yet.");
        walletService.withdrawal(anna, euros.getId(), new BigDecimal("15.00"), "Shoes");
        forget();
        assertThat(page("/exchange", anna)).contains("There is not enough in Vault Zero yet.");

        publish("1.3");

        assertBalances("5.00", "100.00");
        assertThat(waiting()).isEmpty();
        assertThat(latest().getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(latest().getFailureReason()).isEqualTo("Not enough funds");
        assertThat(page("/transactions", anna)).contains("To Dollars", "Not enough funds");

        walletService.topUp(anna, euros.getId(), new BigDecimal("50.00"));
        publish("1.4");
        assertBalances("55.00", "100.00");
    }

    @Test
    @DisplayName("New rates may be published between finding an exchange and making it")
    void whenTheRateIsGoneAgain_thenTheExchangeGoesOnWaiting() throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);

        orderService.carryOut(waiting().get(0).getId());

        assertBalances("20.00", "100.00");
        assertThat(waiting()).hasSize(1);
        assertThat(transactionService.getAllByUserId(anna.getId())).noneMatch(
                transaction -> transaction.getStatus() == TransactionStatus.FAILED);
    }

    @Test
    void whenThereIsOnlyEnoughForOne_thenItIsTheOneThatHasWaitedLongest() throws Exception {
        for (String amount : List.of("15", "14", "13")) {
            send(order(euros, dollars, amount, "1.3"), anna);
        }

        publish("1.3");

        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("5.00");
        assertThat(waiting()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"Vault Zero, Inactive wallet", "Dollars, %s is frozen"})
    @DisplayName("A frozen wallet on either side leads to a message, and no money is lost")
    void whenAWalletIsFrozen_thenNothingIsExchanged(String frozen, String reason) throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);
        assertThat(page("/exchange", anna)).doesNotContain(" is frozen.");
        walletService.setFrozen(anna, (frozen.equals("Dollars") ? dollars : euros).getId(), true);
        forget();
        assertThat(page("/exchange", anna)).contains(frozen + " is frozen.");

        publish("1.3");

        assertBalances("20.00", "100.00");
        assertThat(waiting()).isEmpty();
        assertThat(latest().getFailureReason()).isEqualTo(reason);
        assertThat(text(page("/transactions/" + latest().getId(), anna))).contains(reason.replace("%s", "Dollars"));
    }

    @Test
    void whenTheAccountWasDeactivated_thenNothingIsExchanged() throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);
        userService.switchStatus(anna.getId());
        forget();

        publish("1.3");

        assertBalances("20.00", "100.00");
        assertThat(waiting()).isEmpty();
        assertThat(latest().getFailureReason()).isEqualTo("The account was deactivated");
    }

    @Test
    void whenItIsCancelledInTime_thenNothingIsExchanged() throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);
        String address = "/exchange/orders/" + waiting().get(0).getId();
        User boris = register("boris99");

        assertThat(sendAndFollow(delete(address), boris)).contains("This exchange is not waiting any more.");
        assertThat(waiting()).hasSize(1);

        assertThat(sendAndFollow(delete(address), anna))
                .contains("€10.00 will not be exchanged.").doesNotContain("€10.00 to Dollars");
        // The rate may have been faster, so the page says that there was nothing to cancel
        assertThat(sendAndFollow(delete(address), anna)).contains("This exchange is not waiting any more.");

        publish("1.4");
        assertBalances("20.00", "100.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.25", "1.2500", "1.2", "0.01"})
    void whenTheRateIsThatGoodAlready_thenThereIsNothingToWaitFor(String rate) throws Exception {
        assertThat(sendAndFollow(order(euros, dollars, "10", rate), anna))
                .contains("1 EUR buys that much already. You can exchange it now.", "data-open-now=\"true\"");
        assertThat(waiting()).isEmpty();
    }

    @Test
    @DisplayName("Of 0.93457944 euros the page shows 0.93458. Whoever types that means the rate they see")
    void whenTheRateIsTheOneOnThePage_thenThereIsNothingToWaitFor() throws Exception {
        publish("1.07");

        assertThat(sendAndFollow(order(dollars, euros, "10", "0.93458"), anna)).contains("1 USD buys that much already.");
        assertThat(sendAndFollow(order(dollars, euros, "10", "0.93459"), anna))
                .contains("$10.00 will be exchanged when 1 USD = 0.93459 EUR.");
    }

    @ParameterizedTest
    @CsvSource({
            "10, '', Enter a rate",
            "10, 0, Enter a rate above zero",
            "10, soon, Enter a rate like 1.0695",
            "10, 1.3000001, 'Enter a rate like 1.0695, with at most six decimals'",
            "'', 1.3, Enter an amount",
            "0, 1.3, Enter an amount above zero",
            "10.005, 1.3, 'Enter an amount like 12.50, with at most two decimals'",
            "some, 1.3, Enter an amount like 12.50"
    })
    void whenTheFormHasAMistake_thenItSaysWhich(String amount, String rate, String reason) throws Exception {
        assertThat(sendAndFollow(order(euros, dollars, amount, rate), anna)).contains(reason, "data-open-now=\"true\"",
                "value=\"" + amount + "\"", "value=\"" + rate + "\"");
        assertThat(waiting()).isEmpty();
    }

    @Test
    @DisplayName("Of one cent nothing would arrive if the other currency is worth more")
    void whenNothingWouldArrive_thenItIsTooLittle() throws Exception {
        assertThat(sendAndFollow(order(dollars, euros, "0.01", "0.9"), anna))
                .contains("This is too little to exchange");
        assertThat(waiting()).isEmpty();
    }

    @Test
    @DisplayName("Pressing the button twice does not exchange the money twice")
    void whenTheSameExchangeIsWaiting_thenOnceIsEnough() throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);

        assertThat(sendAndFollow(order(euros, dollars, "10.00", "1,30"), anna))
                .contains("This exchange is waiting already");
        assertThat(sendAndFollow(order(euros, dollars, "9", "1.3"), anna)).contains("€9.00 will be exchanged");
        assertThat(waiting()).hasSize(2);
    }

    @Test
    void whenTenAreWaiting_thenOneHasToGoFirst() throws Exception {
        for (int number = 1; number <= 10; number++) {
            send(order(euros, dollars, String.valueOf(number), "1.3"), anna);
        }

        assertThat(sendAndFollow(order(euros, dollars, "11", "1.3"), anna))
                .contains("10 exchanges are waiting already. Cancel one of them first.");
        assertThat(waiting()).hasSize(10);
        assertThat(waiting().get(0).getAmount()).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("Two wallets in the same currency have no rate to wait for")
    void whenNothingIsConverted_thenThereIsNothingToWaitFor() throws Exception {
        User boris = switchTo(SubscriptionType.PREMIUM, register("boris99"));
        Wallet savings = walletService.open(boris, "Savings", walletOf(boris).getCurrency());
        boris = reload(boris);

        assertThat(page(exchange(walletOf(boris), savings), boris)).doesNotContain("Wait for a better rate");
        assertThat(sendAndFollow(order(walletOf(boris), savings, "10", "1.3"), boris))
                .contains("Choose two wallets with different currencies.");
        assertThat(sendAndFollow(order(walletOf(boris), walletOf(boris), "10", "1.3"), boris))
                .contains("Choose two wallets with different currencies.");
        assertThat(sendAndFollow(post("/exchange/orders").param("amount", "10").param("rate", "1.3"), boris))
                .contains("Choose two wallets first.");
        assertThat(orderService.getWaiting(boris.getId())).isEmpty();
    }

    @Test
    void whenAWalletIsFrozenAlready_thenThereIsNoUseInWaiting() throws Exception {
        walletService.setFrozen(anna, dollars.getId(), true);

        assertThat(sendAndFollow(order(euros, dollars, "10", "1.3"), anna))
                .contains("Dollars is frozen. Unfreeze it first.");
        assertThat(waiting()).isEmpty();
    }

    @Test
    void whenAWalletIsSomebodyElses_thenItIsNotFound() throws Exception {
        User boris = register("boris99");

        for (List<Wallet> pair : List.of(List.of(walletOf(boris), dollars), List.of(dollars, walletOf(boris)))) {
            assertThat(send(order(pair.get(0), pair.get(1), "10", "1.3"), boris).getResponse().getStatus())
                    .isEqualTo(404);
        }
        assertThat(orderService.getWaiting(boris.getId())).isEmpty();
    }

    @Test
    @DisplayName("The dialog begins with the amount that is on the page, and afterwards the page is as it was before")
    void whenSomebodyWaits_thenThePageStaysAsItWas() throws Exception {
        String page = exchange(euros, dollars, "&days=90");
        String filledIn = page(page + "&amount=12.5", anna);
        assertThat(filledIn).contains("Wait for a better rate", "It is 1.25 now.");
        assertThat(count("value=\"12.5\"", filledIn)).isEqualTo(2);

        assertThat(send(order(euros, dollars, "10", "1.3").param("days", "90"), anna)
                .getResponse().getRedirectedUrl()).isEqualTo(page);
        assertThat(send(order(euros, dollars, "10", "").param("days", "90"), anna)
                .getResponse().getRedirectedUrl()).isEqualTo(page);
        UUID id = waiting().get(0).getId();
        assertThat(send(delete("/exchange/orders/" + id).param("from", euros.getId().toString())
                .param("to", dollars.getId().toString()).param("days", "90"), anna)
                .getResponse().getRedirectedUrl()).isEqualTo(page);
    }

    @Test
    @DisplayName("Amounts are hidden here as well if somebody wants that")
    void whenAmountsAreHidden_thenThoseThatWaitAre() throws Exception {
        send(order(euros, dollars, "10", "1.3"), anna);

        String page = mockMvc.perform(get("/exchange").cookie(new Cookie("amounts", "hidden"))
                .with(user(as(anna, UserRole.USER)))).andReturn().getResponse().getContentAsString();

        assertThat(page).contains("€•••• to Dollars").doesNotContain("€10.00");
    }
}
