package app.web;

import app.card.model.Card;
import app.card.service.CardService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.dto.TransferRequest;
import app.web.view.ViewFormat;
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
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@DisplayName("Shops that charge a card again and again, and shops that may not")
class RecurringPaymentPagesTests extends SignedInPages {

    private static final Pattern CONTRACT = Pattern.compile("action=\"/cards/recurring/([0-9a-f-]{36})\"");

    private static final String NOT_THE_CONTRACT = "Blocking a shop stops its payments, not your contract with it.";

    @Autowired
    private CardService cardService;

    @Autowired
    private TransactionService transactionService;

    /** On the Premium plan, with €100.00 in Vault Zero and the card Everyday. */
    private User anna;

    private Card everyday;

    /** On the Standard plan, with €20.00. */
    private User boris;

    @BeforeEach
    void setUp() throws Exception {
        boris = register("boris99");
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("80.00"));
        anna = reload(anna);
        everyday = create(anna, "Everyday", false);
    }

    private Card create(User owner, String name, boolean singleUse) throws Exception {
        send(post("/cards").param("name", name).param("colour", "IRIS").param("singleUse", String.valueOf(singleUse))
                .param("wallet", walletOf(owner).getId().toString()), owner);

        return cardService.getAll(owner.getId()).stream()
                .filter(card -> card.getName().equals(name)).findFirst().orElseThrow();
    }

    private static MockHttpServletRequestBuilder pay(Card card, String shop, String amount, String frequency) {
        return post("/cards/" + card.getId() + "/payments")
                .param("shop", shop).param("amount", amount).param("frequency", frequency);
    }

    /** The radio of Magpie Music, for €9.99 a month. */
    private static MockHttpServletRequestBuilder subscribe(Card card) {
        return pay(card, "MAGPIE_MUSIC", "9.99", "MONTHLY");
    }

    private static MockHttpServletRequestBuilder block(String shop, boolean blocked) {
        return patch("/cards/shops/" + shop).param("blocked", String.valueOf(blocked));
    }

    private static MockHttpServletRequestBuilder blockShopOf(Transaction payment, boolean blocked) {
        return patch("/transactions/" + payment.getId() + "/shop").param("blocked", String.valueOf(blocked));
    }

    /** What the page can end. */
    private static List<String> contractsIn(String html) {
        return CONTRACT.matcher(html).results().map((MatchResult found) -> found.group(1)).toList();
    }

    private static String shown(LocalDate day) {
        return new ViewFormat().date(day);
    }

    private static String nameOf(Card card) {
        return "%s •• %s".formatted(card.getName(), card.getLastFour());
    }

    private static String inAMonth() {
        return shown(LocalDate.now().plusMonths(1));
    }

    private Transaction latest(User account) {
        forget();
        return transactionService.getLatestByUserId(account.getId(), 1).get(0);
    }

    private void assertBalance(User owner, String expected) {
        assertThat(walletOf(reload(owner)).getBalance()).isEqualByComparingTo(expected);
    }

    /* ------------------------------------------------------------- beginning */

    @Test
    @DisplayName("A payment that repeats puts the shop on the list, with the day of the next one")
    void whenAPaymentRepeats_thenTheShopIsOnTheList() throws Exception {
        assertThat(page("/cards", anna)).contains("How often", "Every month").doesNotContain("Recurring payments");

        String payment = sendAndFollow(subscribe(everyday), anna);

        assertThat(payment).contains("Magpie Music", "-€9.99", "Completed",
                "€9.99 every month with " + nameOf(everyday) + ", next on " + inAMonth());
        String cards = page("/cards", anna);
        assertThat(cards).contains("Recurring payments", "Magpie Music", "€9.99", NOT_THE_CONTRACT,
                "Every month, next on " + inAMonth() + " with " + nameOf(everyday),
                "Last one paid on " + shown(LocalDate.now()));
        assertThat(contractsIn(cards)).hasSize(1);
        assertBalance(anna, "90.01");
    }

    @Test
    void whenItRepeatsEveryWeek_thenTheNextOneIsInAWeek() throws Exception {
        send(pay(everyday, "CITY_TRAM", "18", "WEEKLY"), anna);

        assertThat(page("/cards", anna)).contains(
                "City Tram", "Every week, next on " + shown(LocalDate.now().plusWeeks(1)));
    }

    @Test
    @DisplayName("A payment that is made once, or that does not go through, is not the beginning of anything")
    void whenItIsPaidOnce_orDeclined_thenNothingRepeats() throws Exception {
        assertThat(sendAndFollow(pay(everyday, "MAGPIE_MUSIC", "9.99", "ONCE"), anna)).contains("Completed");
        assertThat(sendAndFollow(pay(everyday, "MAGPIE_MUSIC", "900", "MONTHLY"), anna)).contains("Not enough funds");

        assertThat(page("/cards", anna)).doesNotContain("Recurring payments");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "SOMETIMES"})
    void whenHowOftenMakesNoSense_thenTheDialogOpensAgain(String frequency) throws Exception {
        String html = sendAndFollow(pay(everyday, "MAGPIE_MUSIC", "9.99", frequency), anna);

        assertThat(html).contains("Choose how often", "id=\"pay-" + everyday.getId() + "\"", "data-open-now=\"true\"");
        assertBalance(anna, "100.00");
    }

    @Test
    @DisplayName("The one that comes next is at the top, whoever charges it")
    void whenThereAreSeveral_thenTheNextOneComesFirst() throws Exception {
        Card other = create(anna, "Other", false);
        send(subscribe(everyday), anna);
        send(pay(other, "TOWN_ENERGY", "30", "MONTHLY"), anna);
        send(pay(everyday, "CITY_TRAM", "18", "WEEKLY"), anna);

        String cards = page("/cards", anna);

        assertThat(contractsIn(cards)).hasSize(3);
        assertThat(cards.substring(cards.indexOf("id=\"recurring\"")))
                .containsSubsequence("City Tram", nameOf(everyday), "Magpie Music", "Town Energy", nameOf(other));
    }

    /* -------------------------------------------------------------- blocking */

    @Test
    @DisplayName("A blocked shop gets nothing from any card, and the payment says why")
    void whenAShopIsBlocked_thenNoCardPaysThere() throws Exception {
        Card other = create(anna, "Other", false);

        assertThat(sendAndFollow(block("MAGPIE_MUSIC", true), anna))
                .contains("Magpie Music is blocked. Your cards decline what it charges.");

        for (Card card : List.of(everyday, other)) {
            for (String frequency : List.of("ONCE", "MONTHLY")) {
                assertThat(sendAndFollow(pay(card, "MAGPIE_MUSIC", "9.99", frequency), anna))
                        .contains("Failed", "Shop is blocked");
            }
        }
        assertThat(sendAndFollow(pay(other, "CORNER_MARKET", "5", "ONCE"), anna)).contains("Completed");
        assertBalance(anna, "95.00");

        assertThat(sendAndFollow(block("MAGPIE_MUSIC", false), anna))
                .contains("Magpie Music can charge your cards again.");
        assertThat(sendAndFollow(pay(other, "MAGPIE_MUSIC", "9.99", "ONCE"), anna)).contains("Completed");
        assertBalance(anna, "85.01");
    }

    @Test
    void whenSomebodyBlocksAShop_thenOthersStillPayThere() throws Exception {
        send(block("MAGPIE_MUSIC", true), anna);

        Card card = create(boris, "Mine", false);

        assertThat(sendAndFollow(pay(card, "MAGPIE_MUSIC", "9.99", "ONCE"), boris)).contains("Completed");
        assertThat(page("/cards", boris)).doesNotContain("Blocked shops");
    }

    @Test
    @DisplayName("A shop on the list that is blocked stays there, because the contract with it goes on")
    void whenAShopOnTheListIsBlocked_thenItStaysThere() throws Exception {
        send(subscribe(everyday), anna);

        String cards = sendAndFollow(block("MAGPIE_MUSIC", true), anna);

        assertThat(contractsIn(cards)).hasSize(1);
        assertThat(cards).contains("Every month, will be declined on " + inAMonth() + " with " + nameOf(everyday),
                "Blocked", "Unblock", NOT_THE_CONTRACT).doesNotContain("next on", "Blocked shops");
    }

    @Test
    @DisplayName("Blocked shops that do not charge regularly can be found again, too")
    void whenOtherShopsAreBlocked_thenTheyAreListed() throws Exception {
        String cards = sendAndFollow(block("CORNER_MARKET", true), anna);

        assertThat(cards).contains("Blocked shops", "Corner Market", "Unblock").doesNotContain("Recurring payments");
        // It would be declined, so the dialog says so before
        assertThat(cards).contains("Corner Market (groceries, blocked)", "Magpie Music (entertainment)");

        send(subscribe(everyday), anna);
        assertThat(page("/cards", anna)).contains("Recurring payments", "Blocked shops");
        assertThat(sendAndFollow(block("MAGPIE_MUSIC", true), anna)).contains("Other blocked shops");
        assertThat(sendAndFollow(block("CORNER_MARKET", false), anna)).doesNotContain("locked shops");
    }

    @Test
    void whenAShopIsBlockedTwice_orWasNotBlocked_thenNothingBreaks() throws Exception {
        assertThat(sendAndFollow(block("CORNER_MARKET", false), anna)).doesNotContain("Blocked shops");

        send(block("CORNER_MARKET", true), anna);
        assertThat(sendAndFollow(block("CORNER_MARKET", true), anna)).contains("Corner Market is blocked.");

        assertThat(sendAndFollow(block("CORNER_MARKET", false), anna)).doesNotContain("Blocked shops");
        assertThat(send(block("NOWHERE", true), anna).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("A shop can be blocked where one of its payments is looked at")
    void whenThePaymentIsOpen_thenItsShopCanBeBlockedThere() throws Exception {
        assertThat(sendAndFollow(pay(everyday, "CORNER_MARKET", "5", "ONCE"), anna))
                .contains("At Corner Market", "Block this shop").doesNotContain("This shop is blocked");
        Transaction payment = latest(anna);

        String blocked = sendAndFollow(blockShopOf(payment, true), anna);

        assertThat(blocked).contains("At Corner Market", payment.getId().toString(), "Unblock this shop",
                "Corner Market is blocked. Your cards decline what it charges.",
                "This shop is blocked. That stops its payments, not a contract with it.");
        assertThat(sendAndFollow(pay(everyday, "CORNER_MARKET", "5", "ONCE"), anna)).contains("Shop is blocked");

        assertThat(sendAndFollow(blockShopOf(payment, false), anna))
                .contains("Corner Market can charge your cards again.", "Block this shop")
                .doesNotContain("This shop is blocked");
    }

    @Test
    void whenThePaymentWentToAPerson_thenThereIsNoShopToBlock() throws Exception {
        walletService.transfer(anna, TransferRequest.builder().walletId(walletOf(anna).getId())
                .recipientUsername("boris99").amount(new BigDecimal("5")).build());
        Transaction payment = latest(anna);

        assertThat(page("/transactions/" + payment.getId(), anna)).contains("You and boris99")
                .doesNotContain("Block this shop");
        assertThat(send(blockShopOf(payment, true), anna).getResponse().getStatus()).isEqualTo(404);
    }

    /* ---------------------------------------------------------------- ending */

    @Test
    @DisplayName("When a contract ends, the shop is gone from the list. What was paid stays in the activity")
    void whenAContractEnds_thenTheShopChargesNothingMore() throws Exception {
        send(subscribe(everyday), anna);
        Transaction payment = latest(anna);
        String contract = contractsIn(page("/cards", anna)).get(0);

        assertThat(sendAndFollow(delete("/cards/recurring/" + contract), anna))
                .contains("Magpie Music no longer charges Everyday.").doesNotContain("Recurring payments");

        assertThat(page("/transactions/" + payment.getId(), anna)).contains("-€9.99").doesNotContain("next on");
        // Pressed twice, or in a page that is older than that
        assertThat(send(delete("/cards/recurring/" + contract), anna).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("The dialog that deletes a card says who can no longer charge it")
    void whenACardIsDeleted_thenNobodyChargesItAnymore() throws Exception {
        Card other = create(anna, "Other", false);
        send(subscribe(everyday), anna);
        send(pay(everyday, "TOWN_ENERGY", "30", "MONTHLY"), anna);
        send(pay(everyday, "TOWN_ENERGY", "3", "WEEKLY"), anna);
        send(pay(other, "CITY_TRAM", "18", "WEEKLY"), anna);
        send(block("MAGPIE_MUSIC", true), anna);

        assertThat(page("/cards", anna)).contains(
                "Shops that charge it regularly get nothing more: Magpie Music and Town Energy.",
                "Shops that charge it regularly get nothing more: City Tram.");

        String cards = sendAndFollow(delete("/cards/" + everyday.getId()), anna);

        assertThat(contractsIn(cards)).hasSize(1);
        assertThat(cards).contains("City Tram", "Blocked shops", "Magpie Music").doesNotContain(nameOf(everyday));
    }

    /* ----------------------------------------------- cards that do not pay */

    @Test
    void whenTheCardIsFrozen_thenTheListSaysThatItWillNotPay() throws Exception {
        send(subscribe(everyday), anna);

        assertThat(sendAndFollow(patch("/cards/" + everyday.getId() + "/frozen").param("frozen", "true"), anna))
                .contains("Every month, will be declined on " + inAMonth(), "Card frozen");
        assertThat(sendAndFollow(patch("/cards/" + everyday.getId() + "/frozen").param("frozen", "false"), anna))
                .contains("Every month, next on " + inAMonth()).doesNotContain("Card frozen");
    }

    @Test
    @DisplayName("A trial that goes on by itself does not get far with a single-use card")
    void whenASingleUseCardHasPaid_thenTheListSaysThatItWillNotPayAgain() throws Exception {
        Card trial = create(anna, "Trial", true);

        assertThat(sendAndFollow(subscribe(trial), anna)).contains("Completed", "will be declined on " + inAMonth());

        assertThat(page("/cards", anna)).contains("Every month, will be declined on " + inAMonth(), "Card used");
    }

    /* ------------------------------------------------------- somebody else's */

    @Test
    @DisplayName("Contracts and payments of other users answer as if they did not exist")
    void whenItBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        send(subscribe(everyday), anna);
        Transaction payment = latest(anna);
        String contract = contractsIn(page("/cards", anna)).get(0);

        for (MockHttpServletRequestBuilder request : List.of(
                delete("/cards/recurring/" + contract), blockShopOf(payment, true), subscribe(everyday))) {
            assertThat(send(request, boris).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(page("/cards", boris)).doesNotContain("Magpie Music", "Recurring payments", "Blocked shops");
        assertThat(contractsIn(page("/cards", anna))).containsExactly(contract);
    }
}
