package app.web;

import app.exchange.model.RateAlert;
import app.exchange.repository.RateAlertRepository;
import app.exchange.service.RateAlertService;
import app.job.ExchangeRatesJob;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Money between the user's own wallets, and what a second currency changes on
 * the other pages. The rates are the ones in application-test.properties.
 */
public class ExchangePagesTests extends SignedInPages {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private RateAlertService alertService;

    @Autowired
    private RateAlertRepository alertRepository;

    /** On the Premium plan, with €200.00 in Vault Zero and nothing in Dollars. */
    private User anna;

    /** On the Standard plan, with €20.00. */
    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("180.00"));
        walletService.open(anna, "Dollars", USD);
        anna = reload(anna);
    }

    private Wallet wallet(User owner, String nickname) {
        return reload(owner).getWallets().stream()
                .filter(wallet -> wallet.getNickname().equals(nickname)).findFirst().orElseThrow();
    }

    private void assertBalances(String vaultZero, String other) {
        assertThat(reload(anna).getWallets()).extracting(Wallet::getBalance)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal(vaultZero), new BigDecimal(other));
    }

    private MockHttpServletRequestBuilder exchange(String from, String to, String amount) {
        return post("/exchange").param("amount", amount)
                .param("from", wallet(anna, from).getId().toString())
                .param("to", wallet(anna, to).getId().toString());
    }

    /** The page that comes back instead of an exchange. */
    private String refused(MockHttpServletRequestBuilder form) throws Exception {
        MvcResult result = send(form, anna);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    private String quoted(String from, String to, String amount) throws Exception {
        return page("/exchange?from=%s&to=%s&amount=%s".formatted(
                wallet(anna, from).getId(), wallet(anna, to).getId(), amount), anna);
    }

    private Transaction latest(User account) {
        return transactionService.getLatestByUserId(account.getId(), 1).get(0);
    }

    @Test
    @DisplayName("With exchange.live=false, as in the tests, nobody asks the central bank")
    void whenLiveRatesAreOff_thenThereIsNoJobForThem(@Autowired ObjectProvider<ExchangeRatesJob> job) {
        assertThat(job.getIfAvailable()).isNull();
    }

    /* -------------------------------------------------------------- exchange */

    @Test
    @DisplayName("Rate, fee and what arrives are on the page before anything is confirmed")
    void whenAnAmountIsTyped_thenThePageShowsWhatItGives() throws Exception {
        // 0.5% of 100.00 stay behind, and 99.50 euros are 106.41525 dollars
        assertThat(quoted("Vault Zero", "Dollars", "100")).contains("1 EUR = 1.0695 USD", "Fee (0.5%)", "€0.50",
                "$106.41", "name=\"quoted\" value=\"106.41\"", "Exchange €100.00", "European Central Bank rates of 24 Dec 2026");
        assertBalances("200.00", "0.00");
    }

    @ParameterizedTest
    @CsvSource({"''", "-5", "abc", "0.005"})
    @DisplayName("Half-typed amounts show the rate and no complaint")
    void whenTheAmountIsNotReadyYet_thenOnlyTheRateIsShown(String typed) throws Exception {
        assertThat(quoted("Vault Zero", "Dollars", typed)).contains("1 EUR = 1.0695 USD")
                .doesNotContain("name=\"quoted\"", "class=\"error\"", "aria-invalid");
    }

    @Test
    void whenAnExchangeIsConfirmed_thenBothWalletsChangeAndTheEntrySaysHow() throws Exception {
        String html = sendAndFollow(exchange("Vault Zero", "Dollars", "100").param("quoted", "106.41"), anna);

        assertBalances("100.00", "106.41");
        assertThat(html).contains("To Dollars", "-€100.00", "You got", "$106.41", "1 EUR = 1.0695 USD", "€0.50");

        String arrived = page("/transactions/" + transactionService.getAllByUserId(anna.getId()).stream()
                .filter(transaction -> transaction.getCurrency().equals(USD)).findFirst().orElseThrow().getId(), anna);
        assertThat(arrived).contains("From Vault Zero", "+$106.41", "You exchanged", "€100.00",
                "1 EUR = 1.0695 USD", "€0.50");
    }

    @ParameterizedTest
    @CsvSource({"''", "106.42", "106.40", "0"})
    @DisplayName("Nothing is exchanged for less than, or anything else than, what the page showed")
    void whenTheQuoteIsMissingOrOld_thenThePageShowsItFirst(String quoted) throws Exception {
        String html = refused(exchange("Vault Zero", "Dollars", "100").param("quoted", quoted));

        assertThat(html).contains("Check the rate and the fee, then confirm.", "value=\"106.41\"");
        assertBalances("200.00", "0.00");
    }

    @ParameterizedTest
    @CsvSource({"DEFAULT, 1%, €1.00, 105.88", "ULTIMATE, 0%, €0.00, 106.95"})
    @DisplayName("The fee depends on the plan")
    void whenThePlanChanges_thenSoDoesTheFee(SubscriptionType plan, String percent, String fee, String arrives)
            throws Exception {
        anna = switchTo(plan, anna);

        assertThat(quoted("Vault Zero", "Dollars", "100")).contains("Fee (" + percent + ")", fee, "$" + arrives);
        send(exchange("Vault Zero", "Dollars", "100").param("quoted", arrives), anna);

        assertBalances("100.00", arrives);
    }

    @Test
    @DisplayName("Between two wallets in the same currency money moves as it is, without a fee")
    void whenBothWalletsHaveTheSameCurrency_thenNothingIsLost() throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);
        walletService.open(anna, "Holiday", EUR);
        anna = switchTo(SubscriptionType.DEFAULT, anna);

        assertThat(quoted("Vault Zero", "Holiday", "50")).contains("Move €50.00", "No fee")
                .doesNotContain("1 EUR = ");
        String html = sendAndFollow(exchange("Vault Zero", "Holiday", "50").param("quoted", "50.00"), anna);

        assertThat(html).contains("To Holiday", "-€50.00").doesNotContain("Rate", "You got");
        assertThat(wallet(anna, "Holiday").getBalance()).isEqualByComparingTo("50.00");
        assertThat(wallet(anna, "Vault Zero").getBalance()).isEqualByComparingTo("150.00");
    }

    @Test
    @DisplayName("Without a choice a wallet with another currency is suggested, not simply the next one")
    void whenThereAreSeveralWallets_thenOneWithAnotherCurrencyIsSuggested() throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);
        walletService.open(anna, "Holiday", EUR);

        assertThat(page("/exchange?from=" + wallet(anna, "Holiday").getId(), anna)).contains("1 EUR = 1.0695 USD");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Vault Zero|Vault Zero|5|Choose two different wallets",
            "Vault Zero|Dollars|200.01|There is not that much in Vault Zero",
            "Vault Zero|Dollars|0|above zero",
            "Vault Zero|Dollars|-5|above zero",
            "Vault Zero|Dollars|''|Enter an amount",
            "Vault Zero|Dollars|abc|like 12.50"
    })
    void whenAnExchangeIsNotPossible_thenTheFormSaysWhy(String from, String to, String amount, String reason)
            throws Exception {
        assertThat(refused(exchange(from, to, amount).param("quoted", "5"))).contains(reason, "aria-invalid=\"true\"");
        assertBalances("200.00", "0.00");
    }

    @Test
    @DisplayName("An amount that is worth less than a cent on the other side is not taken")
    void whenNothingWouldArrive_thenTheFormSaysSo() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("0.01"));

        assertThat(refused(exchange("Dollars", "Vault Zero", "0.01").param("quoted", "0.00")))
                .contains("This is too little to exchange");
        assertBalances("200.00", "0.01");
    }

    @ParameterizedTest
    @CsvSource({"Vault Zero, Dollars", "Dollars, Vault Zero"})
    void whenOneOfTheWalletsIsFrozen_thenNothingMoves(String frozen, String other) throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);
        walletService.open(anna, "Holiday", EUR);
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("50.00"));
        walletService.setFrozen(anna, wallet(anna, frozen).getId(), true);

        assertThat(refused(exchange(frozen, other, "5").param("quoted", "5"))).contains(frozen + " is frozen");
        assertThat(refused(exchange(other, frozen, "5").param("quoted", "5"))).contains(frozen + " is frozen");
        assertThat(wallet(anna, "Vault Zero").getBalance()).isEqualByComparingTo("200.00");
        assertThat(wallet(anna, "Dollars").getBalance()).isEqualByComparingTo("50.00");
    }

    @Test
    void whenAllOtherWalletsAreFrozen_thenThePageSaysWhatToDo() throws Exception {
        walletService.setFrozen(anna, wallet(anna, "Dollars").getId(), true);

        assertThat(page("/exchange", anna)).contains("Unfreeze another one of yours")
                .doesNotContain("<form class=\"form\"");
    }

    @Test
    @DisplayName("Wallets of other users answer as if they did not exist, on either side")
    void whenAWalletIsSomebodyElses_thenNothingIsFound() throws Exception {
        String own = walletOf(anna).getId().toString();
        String foreign = walletOf(boris).getId().toString();

        for (List<String> pair : List.of(List.of(own, foreign), List.of(foreign, own))) {
            assertThat(send(post("/exchange").param("from", pair.get(0)).param("to", pair.get(1))
                    .param("amount", "5").param("quoted", "5.00"), anna).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(page("/exchange?from=" + foreign + "&to=" + foreign + "&amount=5", anna)).doesNotContain(foreign);
        assertThat(walletOf(reload(boris)).getBalance()).isEqualByComparingTo("20.00");
        assertBalances("200.00", "0.00");
    }

    @Test
    @DisplayName("If the rates never change there is nothing to wait for, but earlier alerts can still be deleted")
    void whenLiveRatesAreOff_thenNoAlertsAreOffered() throws Exception {
        assertThat(page("/exchange", anna)).doesNotContain("Rate alerts", "Add an alert", "Wait for a better rate");

        alertService.create(anna, EUR, USD, new BigDecimal("1.1"));
        alertService.create(boris, USD, EUR, new BigDecimal("0.9"));

        assertThat(page("/exchange", anna)).contains("Rate alerts", "1 EUR = 1.1 USD", "When it rises, now 1.0695",
                "Delete the alert for 1 EUR = 1.1 USD").doesNotContain("Add an alert", "0.9");
        // With only one wallet there is no form, but still the list
        assertThat(page("/exchange", boris)).contains("1 USD = 0.9 EUR", "When it falls, now 0.93502");
    }

    @Test
    @DisplayName("An alert for a currency that was taken off the configuration rests, and does not stop the others")
    void whenACurrencyIsNoLongerOnOffer_thenItsAlertsRest() throws Exception {
        for (String gone : List.of("JPY", "EUR")) {
            alertRepository.save(RateAlert.builder().owner(boris).fromCurrency(Currency.getInstance(gone))
                    .toCurrency(gone.equals("JPY") ? EUR : Currency.getInstance("JPY"))
                    .target(BigDecimal.ONE).rising(false).createdOn(LocalDateTime.now()).build());
        }
        UUID reached = alertRepository.save(RateAlert.builder().owner(boris).fromCurrency(EUR).toCurrency(USD)
                .target(BigDecimal.ONE).rising(true).createdOn(LocalDateTime.now()).build()).getId();
        forget();

        assertThat(alertService.getReached()).containsExactly(reached);
        assertThat(page("/exchange", boris)).contains("1 EUR = 1 USD").doesNotContain("JPY");
    }

    @Test
    void whenThereIsOnlyOneWallet_thenThePageSaysHowToGetAnother() throws Exception {
        assertThat(page("/exchange", boris)).contains("Your Standard plan includes 1 wallet", "See larger plans")
                .doesNotContain("<form class=\"form\"");
    }

    @Test
    @DisplayName("Whoever has only one wallet sees what its currency is worth in those they could open another in")
    void whenThereIsOnlyOneWallet_thenThePageShowsTheRatesOfToday() throws Exception {
        assertThat(page("/exchange", boris)).contains("What 1 EUR buys", "US Dollar (USD)</dt><dd class=\"num\">1.0695<",
                "British Pound (GBP)</dt><dd class=\"num\">0.83718<", "European Central Bank rates of 24 Dec 2026")
                .doesNotContain("Euro (EUR)");
        assertThat(page("/exchange", anna)).doesNotContain("What 1 EUR buys");

        walletService.setFrozen(anna, wallet(anna, "Vault Zero").getId(), true);
        assertThat(page("/exchange", reload(anna))).contains("What 1 USD buys", "Euro (EUR)</dt><dd class=\"num\">0.93502<")
                .doesNotContain("US Dollar (USD)");
    }

    @Test
    @DisplayName("The page starts with the main wallet and one in another currency, or with the wallet asked for")
    void whenThePageOpens_thenTheWalletsAreChosen() throws Exception {
        String dollars = wallet(anna, "Dollars").getId().toString();

        assertThat(page("/exchange", anna)).contains("1 EUR = 1.0695 USD");
        assertThat(page("/exchange?from=" + dollars, anna)).contains("1 USD = 0.93502 EUR");
    }

    @Test
    @DisplayName("Exchanged money was not spent, and the feed calls it what it is")
    void whenMoneyWasExchanged_thenItIsNoSpending() throws Exception {
        String before = page("/analytics", anna);
        send(exchange("Vault Zero", "Dollars", "100").param("quoted", "106.41"), anna);

        assertThat(figures(page("/analytics", anna))).isEqualTo(figures(before));
        assertThat(page("/transactions?q=exchange", anna)).contains("2 transactions", "To Dollars", "From Vault Zero");
        assertThat(page("/transactions?q=added", anna)).doesNotContain("To Dollars");
    }

    private static String figures(String html) {
        return html.substring(html.indexOf("<dl class=\"figures\">"), html.indexOf("</dl>"));
    }

    /* ------------------------------------------------- the other pages */

    @Test
    @DisplayName("A payment in dollars reaches somebody with euros only as euros, and both can see the rate")
    void whenTheOtherPersonHasNoSuchWallet_thenThePaymentIsConverted() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("50.00"));

        String sent = sendAndFollow(post("/transfers").param("amount", "10").param("recipientUsername", "boris99")
                .param("walletId", wallet(anna, "Dollars").getId().toString()), anna);

        // 9.35016 euros
        assertThat(sent).contains("-$10.00", "boris99 got", "€9.35", "1 USD = 0.93502 EUR").doesNotContain("Fee");
        assertBalances("200.00", "40.00");
        assertThat(walletOf(reload(boris)).getBalance()).isEqualByComparingTo("29.35");
        assertThat(page("/transactions/" + latest(boris).getId(), boris))
                .contains("+€9.35", "anna2026 sent", "$10.00", "1 USD = 0.93502 EUR");
    }

    @Test
    @DisplayName("Money arrives in a wallet with its currency if there is one, even if it is not the main one")
    void whenTheOtherPersonHasSuchAWallet_thenNothingIsConverted() {
        walletService.makeMain(anna, wallet(anna, "Dollars").getId());

        walletService.transfer(reload(boris), TransferRequest.builder().walletId(walletOf(boris).getId())
                .recipientUsername("anna2026").amount(new BigDecimal("5.00")).build());

        assertThat(wallet(anna, "Vault Zero").getBalance()).isEqualByComparingTo("205.00");
        assertThat(wallet(anna, "Dollars").getBalance()).isEqualByComparingTo("0.00");
        assertThat(latest(anna).getConversion()).isNull();
    }

    @Test
    void whenAPaymentIsWorthLessThanACentOnTheOtherSide_thenTheFormSaysSo() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("50.00"));

        assertThat(refused(post("/transfers").param("amount", "0.01").param("recipientUsername", "boris99")
                .param("walletId", wallet(anna, "Dollars").getId().toString())))
                .contains("This is too little to convert");
        assertBalances("200.00", "50.00");
        assertThat(walletOf(reload(boris)).getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("A plan paid from a wallet in dollars costs its price in dollars, which the page says before")
    void whenAPlanIsPaidInAnotherCurrency_thenItsPriceIsConverted() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("60.00"));
        assertThat(page("/subscriptions", anna)).contains("Dollars, $60.00, you pay $53.47")
                .doesNotContain("Vault Zero, €200.00, you pay");

        Transaction charge = subscriptionService.upgrade(reload(anna), UpgradeRequest.builder()
                .period(SubscriptionPeriod.MONTHLY).walletId(wallet(anna, "Dollars").getId()).build(),
                SubscriptionType.ULTIMATE);

        // 53.464305
        assertThat(charge.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
        assertThat(charge.getAmount()).isEqualByComparingTo("53.47");
        assertBalances("200.00", "6.53");
        assertThat(page("/transactions/" + charge.getId(), anna))
                .contains("-$53.47", "Plan price", "€49.99", "1 USD = 0.93502 EUR");
    }

    @Test
    @DisplayName("Totals add up in euros, whatever the wallets have")
    void whenWalletsHaveDifferentCurrencies_thenTheTotalIsInEuros() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("100.00"));

        // 200.00 and 93.50164
        assertThat(page("/home", anna)).contains("€293", ">.50<", "Across 2 wallets, in euros");
        assertThat(page("/home", boris)).contains("€20", "In Vault Zero").doesNotContain("in euros");
    }

    @Test
    @DisplayName("Spending in dollars counts as the euros it was worth")
    void whenMoneyIsSpentInAnotherCurrency_thenAnalyticsAreInEuros() throws Exception {
        walletService.topUp(anna, wallet(anna, "Dollars").getId(), new BigDecimal("100.00"));
        walletService.transfer(reload(anna), TransferRequest.builder().walletId(wallet(anna, "Dollars").getId())
                .recipientUsername("boris99").amount(new BigDecimal("100.00")).build());

        // The plan for 19.99 and 93.50
        assertThat(figures(page("/analytics", anna))).contains("€113.49");
    }

    /* --------------------------------------------------------------- wallets */

    @Test
    void whenAWalletIsOpened_thenItHasTheChosenCurrency() throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);

        String html = sendAndFollow(post("/wallets").param("nickname", "Kronor").param("currency", "SEK"), anna);

        assertThat(html).contains("Kronor is open.");
        assertThat(wallet(anna, "Kronor").getCurrency().getCurrencyCode()).isEqualTo("SEK");
        assertThat(wallet(anna, "Kronor").getBalance()).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest
    @CsvSource({"JPY", "XXX", "euro"})
    void whenACurrencyIsNotOnOffer_thenNoWalletIsOpened(String currency) throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);

        String html = sendAndFollow(post("/wallets").param("nickname", "Yen").param("currency", currency), anna);

        assertThat(html).contains("data-open-now=\"true\"", "Choose one from the list", "value=\"Yen\"");
        assertThat(reload(anna).getWallets()).hasSize(2);
    }

    @Test
    void whenTheWalletsPageOpens_thenEveryCurrencyOnOfferCanBeChosen() throws Exception {
        anna = switchTo(SubscriptionType.ULTIMATE, anna);

        assertThat(page("/wallets", anna)).contains("Euro (EUR)", "US Dollar (USD)", "British Pound (GBP)",
                "Swiss Franc (CHF)", "Polish Zloty (PLN)", "Swedish Krona (SEK)", "Romanian Leu (RON)");
    }

    @Test
    @DisplayName("Making a wallet the main one says what that changes, now that currencies matter too")
    void whenAWalletBecomesTheMainOne_thenTheNoticeIsAboutItsCurrency() throws Exception {
        assertThat(sendAndFollow(patch("/wallets/" + wallet(anna, "Dollars").getId() + "/main"), anna))
                .contains("Dollars is your main wallet now.");
    }

    @Test
    void whenNobodyIsSignedIn_thenTheLoginPageFollows() throws Exception {
        assertThat(mockMvc.perform(get("/exchange")).andReturn().getResponse().getRedirectedUrl()).contains("/login");
        assertThat(mockMvc.perform(get("/exchange").param("from", UUID.randomUUID().toString())
                .with(user(as(anna, UserRole.USER)))).andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
