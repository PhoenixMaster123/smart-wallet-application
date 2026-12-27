package app.web;

import app.card.model.Card;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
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
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@DisplayName("Round-ups")
class RoundUpPagesTests extends SignedInPages {

    private static final String SWITCHED_ON = "aria-checked=\"true\"";

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private TransactionService transactionService;

    /** On the Premium plan, with €100.00 in Vault Zero. */
    private User anna;

    /** Pays from Vault Zero. */
    private Card card;

    /** Belongs to Vault Zero and is still empty. */
    private Pocket holiday;

    @BeforeEach
    void setUp() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("80.00"));
        anna = reload(anna);
        card = createCard(walletOf(anna), "Everyday");
        holiday = createPocket(walletOf(anna), "Holiday");
    }

    private Card createCard(Wallet wallet, String name) throws Exception {
        return createCard(wallet, name, false);
    }

    private Card createCard(Wallet wallet, String name, boolean singleUse) throws Exception {
        send(post("/cards").param("name", name).param("wallet", wallet.getId().toString())
                .param("colour", "IRIS").param("singleUse", String.valueOf(singleUse)), anna);
        return cardService.getAll(anna.getId()).stream()
                .filter(card -> card.getName().equals(name)).findFirst().orElseThrow();
    }

    private Pocket createPocket(Wallet wallet, String name) throws Exception {
        send(post("/pockets").param("name", name).param("wallet", wallet.getId().toString()), anna);
        return pocket(name);
    }

    private Pocket pocket(String name) {
        forget();
        return pocketService.getAll(anna.getId()).stream()
                .filter(pocket -> pocket.getName().equals(name)).findFirst().orElseThrow();
    }

    private static MockHttpServletRequestBuilder roundUps(Pocket pocket, boolean on) {
        return patch("/pockets/" + pocket.getId() + "/round-ups").param("on", String.valueOf(on));
    }

    private static MockHttpServletRequestBuilder times(Pocket pocket, String times) {
        return patch("/pockets/" + pocket.getId() + "/round-ups/times").param("times", times);
    }

    private static MockHttpServletRequestBuilder pay(Card card, String amount) {
        return post("/cards/" + card.getId() + "/payments").param("shop", "CORNER_MARKET").param("amount", amount);
    }

    private List<Transaction> roundUps() {
        forget();
        return transactionService.getAllByUserId(anna.getId()).stream()
                .filter(transaction -> transaction.getCategory() == TransactionCategory.ROUND_UP).toList();
    }

    private void assertMoney(String inWallet, String inPocket) {
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo(inWallet);
        assertThat(pocket("Holiday").getBalance()).isEqualByComparingTo(inPocket);
    }

    /* ------------------------------------------------------------- switching */

    @Test
    void whenRoundUpsAreSwitchedOnAndOff_thenThePageShowsIt() throws Exception {
        assertThat(page("/pockets", anna)).contains("Round up card payments").doesNotContain(SWITCHED_ON);

        assertThat(sendAndFollow(roundUps(holiday, true), anna))
                .contains("Card payments from Vault Zero are now rounded up into Holiday.", SWITCHED_ON);
        assertThat(sendAndFollow(roundUps(holiday, false), anna))
                .contains("Card payments from Vault Zero are no longer rounded up.").doesNotContain(SWITCHED_ON);

        send(pay(card, "12.30"), anna);
        assertMoney("87.70", "0.00");
    }

    @Test
    @DisplayName("Only one pocket of a wallet collects, so choosing another one moves the switch")
    void whenAnotherPocketIsSwitchedOn_thenTheFirstStops() throws Exception {
        Pocket rainyDay = createPocket(walletOf(anna), "Rainy day");
        send(roundUps(holiday, true), anna);

        assertThat(sendAndFollow(roundUps(rainyDay, true), anna)).containsOnlyOnce(SWITCHED_ON);
        send(pay(card, "12.30"), anna);

        assertMoney("87.00", "0.00");
        assertThat(pocket("Rainy day").getBalance()).isEqualByComparingTo("0.70");

        // Switching off one that is off already does not end it for the other
        assertThat(sendAndFollow(roundUps(holiday, false), anna)).containsOnlyOnce(SWITCHED_ON);
        send(pay(card, "1.50"), anna);
        assertThat(pocket("Rainy day").getBalance()).isEqualByComparingTo("1.20");
    }

    @Test
    @DisplayName("If the change of a card payment fills the pocket, nothing more goes in by itself")
    void whenTheChangeReachesTheTarget_thenRegularSavingEnds() throws Exception {
        send(put("/pockets/" + holiday.getId()).param("name", "Holiday").param("targetAmount", "0.70"), anna);
        send(put("/pockets/" + holiday.getId() + "/saving").param("amount", "0.50").param("frequency", "WEEKLY")
                .param("firstDay", LocalDate.now().plusDays(1).toString()), anna);
        send(roundUps(holiday, true), anna);
        assertThat(pocket("Holiday").getSaving()).isNotNull();

        send(pay(card, "12.30"), anna);

        assertMoney("87.00", "0.70");
        assertThat(pocket("Holiday").getSaving()).isNull();
    }

    @Test
    @DisplayName("Without a card there is nothing to round up, and the page says so")
    void whenTheWalletHasNoCard_thenThePageSaysSo() throws Exception {
        String missing = "There is no card for Vault Zero yet.";

        assertThat(sendAndFollow(roundUps(holiday, true), anna)).doesNotContain(missing);
        send(delete("/cards/" + card.getId()), anna);
        assertThat(page("/pockets", anna)).contains(missing);

        // One that was used up does not pay any more either
        send(pay(createCard(walletOf(anna), "Online shop", true), "5"), anna);
        assertThat(page("/pockets", anna)).contains(missing);
    }

    @Test
    void whenACardIsAboutToPay_thenItSaysWhereTheChangeGoes() throws Exception {
        assertThat(page("/cards", anna)).doesNotContain("goes into Holiday");

        send(roundUps(holiday, true), anna);

        assertThat(page("/cards", anna)).contains("What is missing to the next whole amount goes into Holiday.");
    }

    /* ---------------------------------------------------------------- paying */

    @ParameterizedTest
    @DisplayName("The change is what is missing to the next whole amount, down to the last cent in the wallet")
    @CsvSource({"12.30, 87.00, 0.70", "12.01, 87.00, 0.99", "12.99, 87.00, 0.01", "0.50, 99.00, 0.50",
            "99.10, 0.00, 0.90"})
    void whenACardPays_thenTheChangeGoesIntoThePocket(String price, String inWallet, String change)
            throws Exception {
        send(roundUps(holiday, true), anna);

        String html = sendAndFollow(pay(card, price), anna);

        assertMoney(inWallet, change);
        assertThat(html).contains("Corner Market", "Completed", "Round-up", "€" + change + " to Holiday");
        assertThat(page("/transactions", anna)).contains("To Holiday", "Round-up, ", "-€" + change);
    }

    @Test
    @DisplayName("A whole amount has no change, so nothing moves and nothing is recorded")
    void whenThePriceIsAWholeAmount_thenThereIsNoRoundUp() throws Exception {
        send(roundUps(holiday, true), anna);

        assertThat(sendAndFollow(pay(card, "12"), anna)).contains("Completed").doesNotContain("Round-up");

        assertMoney("88.00", "0.00");
        assertThat(roundUps()).isEmpty();
    }

    @Test
    @DisplayName("If too little is left for the change, the payment goes through without it")
    void whenThereIsNotEnoughForTheChange_thenOnlyThePriceIsPaid() throws Exception {
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("0.20"));
        send(roundUps(holiday, true), anna);

        assertThat(sendAndFollow(pay(card, "99.10"), anna)).contains("Completed", "Round-up");
        assertMoney("0.20", "0.90");
        // €0.85 is missing to the next whole amount, but only €0.05 is left
        assertThat(sendAndFollow(pay(card, "0.15"), anna)).contains("Completed").doesNotContain("Round-up", "Failed");

        assertMoney("0.05", "0.90");
        assertThat(roundUps()).hasSize(1).allMatch(entry -> entry.getStatus() == TransactionStatus.SUCCEEDED);
    }

    @Test
    void whenAPaymentIsDeclined_thenNothingIsRoundedUp() throws Exception {
        send(roundUps(holiday, true), anna);

        assertThat(sendAndFollow(pay(card, "100.10"), anna)).contains("Not enough funds").doesNotContain("Round-up");
        send(patch("/cards/" + card.getId() + "/frozen").param("frozen", "true"), anna);
        assertThat(sendAndFollow(pay(card, "12.30"), anna)).contains("Card is frozen").doesNotContain("Round-up");

        assertMoney("100.00", "0.00");
        assertThat(roundUps()).isEmpty();
    }

    @Test
    void whenASingleUseCardPays_thenItsChangeCountsToo() throws Exception {
        Card once = createCard(walletOf(anna), "Online shop", true);
        send(roundUps(holiday, true), anna);

        send(pay(once, "12.30"), anna);
        assertThat(sendAndFollow(pay(once, "12.30"), anna)).contains("Card was already used");

        assertMoney("87.00", "0.70");
    }

    @Test
    @DisplayName("Each wallet has its own pocket for the change, in its own currency")
    void whenThereAreTwoWallets_thenEachHasItsOwnPocket() throws Exception {
        UUID dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD")).getId();
        walletService.topUp(anna, dollars, new BigDecimal("50.00"));
        anna = reload(anna);
        Wallet second = anna.getWallets().stream()
                .filter(wallet -> wallet.getId().equals(dollars)).findFirst().orElseThrow();
        Card newYork = createCard(second, "New York");
        Pocket museum = createPocket(second, "Museum");
        send(roundUps(museum, true), anna);

        send(pay(card, "12.30"), anna);
        assertThat(pocket("Museum").getBalance()).isZero();
        assertThat(sendAndFollow(pay(newYork, "4.60"), anna)).contains("$0.40 to Museum");
        send(roundUps(holiday, true), anna);
        send(pay(card, "12.30"), anna);
        send(pay(newYork, "4.60"), anna);

        assertThat(pocket("Museum").getBalance()).isEqualByComparingTo("0.80");
        assertMoney("74.70", "0.70");
    }

    /* ----------------------------------------------------- more than once */

    @ParameterizedTest
    @DisplayName("The change can go in several times, for one more entry in the activity and not for several")
    @CsvSource({"2, 12.30, 86.30, 1.40", "3, 12.01, 85.02, 2.97", "5, 0.50, 97.00, 2.50", "10, 12.99, 86.91, 0.10",
            "10, 12, 88.00, 0.00"})
    void whenTheChangeIsMultiplied_thenThatMuchGoesIn(String times, String price, String inWallet, String change)
            throws Exception {
        send(roundUps(holiday, true), anna);
        send(times(holiday, times), anna);

        String html = sendAndFollow(pay(card, price), anna);

        assertMoney(inWallet, change);
        assertThat(html).contains("Completed");
        if (change.equals("0.00")) {
            assertThat(roundUps()).isEmpty();
        } else {
            assertThat(html).contains("€" + change + " to Holiday");
            assertThat(roundUps()).singleElement()
                    .satisfies(entry -> assertThat(entry.getAmount()).isEqualByComparingTo(change));
        }
    }

    @Test
    @DisplayName("The page says with an example what a multiple means, and which one is chosen")
    void whenAMultipleIsChosen_thenThePageExplainsIt() throws Exception {
        assertThat(page("/pockets", anna)).contains("When you pay €4.30, another €0.70 goes in here.")
                .doesNotContain("the change");

        assertThat(sendAndFollow(roundUps(holiday, true), anna)).contains("1×", "2×", "3×", "5×", "10×")
                .contains("When you pay €4.30, another €0.70 goes in here.")
                .containsPattern("value=\"1\" aria-pressed=\"true\"");

        assertThat(sendAndFollow(times(holiday, "3"), anna)).contains(
                "Holiday now gets 3 times the change of card payments.",
                "When you pay €4.30, another €2.10 goes in here, 3 times the change.",
                "If there is too little left for it, you only pay the price.")
                .containsPattern("value=\"3\" aria-pressed=\"true\"")
                .containsPattern("value=\"1\" aria-pressed=\"false\"");
        assertThat(page("/cards", anna))
                .contains("3 times what is missing to the next whole amount goes into Holiday.");

        assertThat(sendAndFollow(times(holiday, "1"), anna)).contains(
                "Holiday now gets the change of card payments once.", "another €0.70 goes in here.");

        // Whoever thinks about switching it on again wants to know what it would do
        send(times(holiday, "5"), anna);
        assertThat(sendAndFollow(roundUps(holiday, false), anna))
                .contains("another €3.50 goes in here, 5 times the change.").doesNotContain("5×");
    }

    @Test
    @DisplayName("A payment is never refused because of its round-up, and nothing in between is made up")
    void whenThereIsNotEnoughForTheMultiple_thenOnlyThePriceIsPaid() throws Exception {
        send(roundUps(holiday, true), anna);
        send(times(holiday, "2"), anna);

        assertThat(sendAndFollow(pay(card, "99.10"), anna)).contains("Completed").doesNotContain("Round-up", "Failed");

        assertMoney("0.90", "0.00");
        assertThat(roundUps()).isEmpty();
        // Once would have been possible, twice is not: €0.40 of €0.30
        assertThat(sendAndFollow(pay(card, "0.60"), anna)).contains("Completed").doesNotContain("Round-up");
        assertMoney("0.30", "0.00");
    }

    @Test
    @DisplayName("A pocket keeps its multiple, also while another one collects")
    void whenTheSwitchMoves_thenEachPocketHasItsOwnMultiple() throws Exception {
        Pocket rainyDay = createPocket(walletOf(anna), "Rainy day");
        send(roundUps(holiday, true), anna);
        send(times(holiday, "10"), anna);

        assertThat(sendAndFollow(roundUps(rainyDay, true), anna)).containsPattern("value=\"1\" aria-pressed=\"true\"")
                .doesNotContainPattern("value=\"10\" aria-pressed=\"true\"");
        send(pay(card, "12.90"), anna);
        assertThat(pocket("Rainy day").getBalance()).isEqualByComparingTo("0.10");

        assertThat(sendAndFollow(roundUps(holiday, true), anna))
                .containsPattern("value=\"10\" aria-pressed=\"true\"");
        send(pay(card, "12.90"), anna);
        assertThat(pocket("Holiday").getBalance()).isEqualByComparingTo("1.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "4", "1000"})
    void whenTheMultipleIsNoneOfThose_thenNothingChanges(String times) throws Exception {
        send(roundUps(holiday, true), anna);

        assertThat(sendAndFollow(times(holiday, times), anna))
                .contains("Choose 1, 2, 3, 5 or 10 times the change.")
                .containsPattern("value=\"1\" aria-pressed=\"true\"");
    }

    @Test
    void whenThePocketOfSomebodyElseGetsAMultiple_thenItIsNotFound() throws Exception {
        assertThat(send(times(holiday, "3"), register("boris99")).getResponse().getStatus()).isEqualTo(404);

        assertThat(sendAndFollow(roundUps(holiday, true), anna)).contains("another €0.70 goes in here.");
    }

    /* ----------------------------------------------------- where it does not count */

    @Test
    @DisplayName("The change is still there, so it was not spent: not by the card, not in a budget, not in a chart")
    void whenChangeWasPutAside_thenItDoesNotCountAsSpent() throws Exception {
        send(put("/cards/" + card.getId() + "/limit").param("limit", "13"), anna);
        send(post("/budgets").param("amount", "50"), anna);
        send(roundUps(holiday, true), anna);

        send(pay(card, "12.30"), anna);

        assertThat(page("/cards", anna)).contains("€12.30 of €13.00");
        assertThat(sendAndFollow(pay(card, "0.70"), anna)).contains("Completed");
        // The Premium plan was €19.99
        assertThat(page("/analytics", anna)).contains("€13.00", "€32.99").doesNotContain("Round-up");
        assertThat(page("/budgets", anna)).contains("€32.99");
    }

    /* ----------------------------------------------------------- both entries */

    @Test
    @DisplayName("A payment and its round-up lead to each other")
    void whenAPaymentWasRoundedUp_thenBothEntriesNameTheOther() throws Exception {
        send(roundUps(holiday, true), anna);
        String payment = send(pay(card, "12.30"), anna).getResponse().getRedirectedUrl();
        Transaction roundUp = roundUps().get(0);

        assertThat(page(payment, anna)).contains("href=\"/transactions/" + roundUp.getId() + "\"");
        assertThat(page("/transactions/" + roundUp.getId(), anna))
                .contains("To Holiday", "-€0.70", "href=\"" + payment + "\"", "€12.30 at Corner Market");
    }

    @Test
    void whenSearchingForRoundUps_thenOnlyTheyAreFound() throws Exception {
        send(roundUps(holiday, true), anna);
        send(pay(card, "12.30"), anna);

        assertThat(page("/transactions?q=round-up", anna)).contains("To Holiday").doesNotContain("Corner Market");
    }

    @Test
    @DisplayName("The pocket tells what the change has brought, no matter what else went in or out")
    void whenChangeHasComeIn_thenThePocketTellsHowMuch() throws Exception {
        assertThat(sendAndFollow(roundUps(holiday, true), anna)).doesNotContain("so far");
        send(pay(card, "12.30"), anna);
        send(pay(card, "4.50"), anna);
        send(post("/pockets/" + holiday.getId() + "/deposits").param("amount", "10"), anna);
        send(post("/pockets/" + holiday.getId() + "/withdrawals").param("amount", "11"), anna);

        assertThat(page("/pockets", anna)).contains("€1.20 so far");
        assertMoney("83.00", "0.20");
        assertThat(sendAndFollow(roundUps(holiday, false), anna)).doesNotContain("so far");
    }

    /* --------------------------------------------------- closing, somebody else */

    @Test
    @DisplayName("Without the pocket, payments go on as before")
    void whenThePocketIsClosed_thenNothingIsRoundedUpAnyMore() throws Exception {
        send(roundUps(holiday, true), anna);
        send(pay(card, "12.30"), anna);

        send(delete("/pockets/" + holiday.getId()), anna);

        Wallet wallet = walletOf(reload(anna));
        assertThat(wallet.getBalance()).isEqualByComparingTo("87.70");
        assertThat(wallet.getRoundUpsInto()).isNull();
        assertThat(sendAndFollow(pay(card, "12.30"), anna)).contains("Completed").doesNotContain("Round-up");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("75.40");
    }

    @Test
    void whenAPocketOfTheSameWalletIsClosed_thenTheOtherGoesOnCollecting() throws Exception {
        Pocket rainyDay = createPocket(walletOf(anna), "Rainy day");
        send(roundUps(holiday, true), anna);

        send(delete("/pockets/" + rainyDay.getId()), anna);
        send(pay(card, "12.30"), anna);

        assertMoney("87.00", "0.70");
    }

    @Test
    @DisplayName("The pocket of another user answers as if it did not exist")
    void whenThePocketBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        User boris = register("boris99");

        assertThat(send(roundUps(holiday, true), boris).getResponse().getStatus()).isEqualTo(404);

        assertThat(walletOf(reload(anna)).getRoundUpsInto()).isNull();
        assertThat(walletOf(reload(boris)).getRoundUpsInto()).isNull();
    }
}
