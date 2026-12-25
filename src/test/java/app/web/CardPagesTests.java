package app.web;

import app.card.model.Card;
import app.card.model.CardStatus;
import app.card.service.CardService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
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
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@DisplayName("Cards")
class CardPagesTests extends SignedInPages {

    @Autowired
    private CardService cardService;

    @Autowired
    private TransactionService transactionService;

    /** On the Premium plan, with €100.00 in Vault Zero. */
    private User anna;

    /** On the Standard plan, with €20.00. */
    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("80.00"));
        anna = reload(anna);
    }

    private static MockHttpServletRequestBuilder newCard(Wallet wallet, String name) {
        return post("/cards").param("name", name).param("wallet", wallet.getId().toString()).param("colour", "IRIS");
    }

    private Card card(User owner, String name) {
        forget();
        return cardService.getAll(owner.getId()).stream()
                .filter(card -> card.getName().equals(name)).findFirst().orElseThrow();
    }

    private Card create(User owner, String name) throws Exception {
        send(newCard(walletOf(owner), name), owner);
        return card(owner, name);
    }

    private Card createForOnePayment(User owner, String name) throws Exception {
        send(newCard(walletOf(owner), name).param("singleUse", "true"), owner);
        return card(owner, name);
    }

    private static MockHttpServletRequestBuilder pay(Card card, String amount) {
        return post("/cards/" + card.getId() + "/payments").param("shop", "CORNER_MARKET").param("amount", amount);
    }

    private static MockHttpServletRequestBuilder limit(Card card, String amount) {
        return put("/cards/" + card.getId() + "/limit").param("limit", amount);
    }

    private static MockHttpServletRequestBuilder freeze(Card card, boolean frozen) {
        return patch("/cards/" + card.getId() + "/frozen").param("frozen", String.valueOf(frozen));
    }

    private Transaction latest(User account) {
        forget();
        return transactionService.getLatestByUserId(account.getId(), 1).get(0);
    }

    /** Pays and says how it went: null, or the reason why not. */
    private String payAndSee(User owner, Card card, String amount) throws Exception {
        String html = sendAndFollow(pay(card, amount), owner);
        Transaction payment = latest(owner);

        assertThat(html).contains(payment.getId().toString(), "Corner Market");
        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            assertThat(html).contains("Completed");
            return null;
        }
        assertThat(html).contains("Failed", payment.getFailureReason());
        return payment.getFailureReason();
    }

    private void assertBalance(User owner, String expected) {
        assertThat(walletOf(reload(owner)).getBalance()).isEqualByComparingTo(expected);
    }

    /* -------------------------------------------------------------- creating */

    @Test
    @DisplayName("A new card shows its name, its wallet and the last four digits, and no more digits exist")
    void whenACardIsCreated_thenItIsOnThePage() throws Exception {
        assertThat(page("/cards", anna)).contains("No cards yet.");

        String html = sendAndFollow(newCard(walletOf(anna), " Everyday "), anna);

        Card card = card(anna, "Everyday");
        assertThat(card.getLastFour()).matches("\\d{4}");
        assertThat(html).contains("Everyday is ready to use.", card.getLastFour(), "Vault Zero", "paycard-iris");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|IRIS|Give the card a name",
            "'   '|IRIS|Give the card a name",
            "A name with thirty-one letters.|IRIS|Use at most 30 characters",
            "Everyday|''|Choose a colour",
            "Everyday|PINK|Choose a colour"
    })
    void whenSomethingIsMissing_thenTheDialogOpensAgainAndSaysWhat(String name, String colour, String reason)
            throws Exception {
        String html = sendAndFollow(post("/cards").param("name", name).param("colour", colour)
                .param("wallet", walletOf(anna).getId().toString()), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(cardService.getAll(anna.getId())).isEmpty();
    }

    @Test
    void whenNoWalletIsChosen_orAFrozenOne_thenTheDialogSaysSo() throws Exception {
        assertThat(sendAndFollow(post("/cards").param("name", "Everyday").param("colour", "IRIS"), anna))
                .contains("Choose a wallet");

        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        assertThat(sendAndFollow(newCard(walletOf(anna), "Everyday"), anna))
                .contains("Vault Zero is frozen. Unfreeze it first.");
        assertThat(cardService.getAll(anna.getId())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "DEFAULT|1|Your Standard plan includes 1 card.",
            "PREMIUM|3|Your Premium plan includes 3 cards.",
            "ULTIMATE|10|Your Ultimate plan includes 10 cards."
    })
    void whenThePlanIsFull_thenNoOtherCardIsCreated(SubscriptionType plan, int allowed, String reason)
            throws Exception {
        if (plan != anna.getPlan()) {
            anna = switchTo(plan, anna);
        }
        for (int i = 1; i <= allowed; i++) {
            assertThat(page("/cards", anna)).contains("data-open=\"new-card\"");
            create(anna, "Card " + i);
        }

        assertThat(page("/cards", anna)).contains(reason).doesNotContain("data-open=\"new-card\"");
        send(newCard(walletOf(anna), "One too many"), anna);

        assertThat(cardService.getAll(anna.getId())).hasSize(allowed);
    }

    @Test
    @DisplayName("Names are text, whatever they look like")
    void whenANameHasMarkup_thenItIsShownAsItIs() throws Exception {
        assertThat(sendAndFollow(newCard(walletOf(anna), "<b>Mine</b>"), anna))
                .contains("&lt;b&gt;Mine&lt;/b&gt;").doesNotContain("<b>Mine</b>");
    }

    /* ---------------------------------------------------------------- paying */

    @Test
    @DisplayName("A payment leaves the wallet and tells shop, category and card")
    void whenACardPays_thenTheMoneyLeavesItsWallet() throws Exception {
        Card card = create(anna, "Everyday");

        String html = sendAndFollow(pay(card, "12.50"), anna);

        assertBalance(anna, "87.50");
        assertThat(html).contains("Corner Market", "-€12.50", "Completed", "Everyday •• " + card.getLastFour());
        assertThat(page("/transactions?q=groceries", anna)).contains("Corner Market", "Groceries, ");
        assertThat(page("/analytics", anna)).contains("Groceries", "Corner Market", "shopping-cart");
        assertThat(page("/cards", anna)).contains("€12.50");
    }

    @Test
    @DisplayName("A card pays in the currency of its wallet, and so does its limit count")
    void whenTheWalletIsInDollars_thenSoIsThePayment() throws Exception {
        UUID dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD")).getId();
        walletService.topUp(anna, dollars, new BigDecimal("50.00"));
        send(post("/cards").param("name", "New York").param("wallet", dollars.toString())
                .param("colour", "PINE"), anna);
        Card card = card(anna, "New York");
        send(limit(card, "30"), anna);

        assertThat(sendAndFollow(pay(card, "20"), anna)).contains("-$20.00");
        assertThat(page("/cards", anna)).contains("$20.00 of $30.00");
        assertThat(payAndSee(anna, card, "10.01")).isEqualTo("Over the monthly limit");
        assertBalance(anna, "100.00");
    }

    @Test
    void whenACardIsFrozen_thenItsPaymentsAreDeclinedUntilItIsNot() throws Exception {
        Card card = create(anna, "Everyday");

        assertThat(sendAndFollow(freeze(card, true), anna)).contains("Everyday is frozen.", "Unfreeze");
        assertThat(payAndSee(anna, card, "5")).isEqualTo("Card is frozen");
        assertBalance(anna, "100.00");

        assertThat(sendAndFollow(freeze(card, false), anna)).contains("Everyday can be used again.");
        assertThat(payAndSee(anna, card, "5")).isNull();
        assertBalance(anna, "95.00");
    }

    @Test
    void whenThereIsNotEnoughMoney_orTheWalletIsFrozen_thenThePaymentIsDeclined() throws Exception {
        Card card = create(anna, "Everyday");

        assertThat(payAndSee(anna, card, "100.01")).isEqualTo("Not enough funds");
        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        assertThat(payAndSee(anna, card, "5")).isEqualTo("Inactive wallet");

        assertBalance(anna, "100.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CORNER_MARKET|''|Enter an amount", "CORNER_MARKET|0|above zero", "CORNER_MARKET|-5|above zero",
            "CORNER_MARKET|abc|like 12.50", "CORNER_MARKET|0.005|two decimals", "''|5|Choose a shop",
            "NOWHERE|5|Choose a shop"
    })
    void whenAPaymentMakesNoSense_thenTheDialogOpensAgain(String shop, String amount, String reason)
            throws Exception {
        Card card = create(anna, "Everyday");

        String html = sendAndFollow(post("/cards/" + card.getId() + "/payments")
                .param("shop", shop).param("amount", amount), anna);

        assertThat(html).contains(reason, "id=\"pay-" + card.getId() + "\"", "data-open-now=\"true\"");
        assertBalance(anna, "100.00");
    }

    /* ---------------------------------------------------------- monthly limit */

    @Test
    @DisplayName("The limit can be used up to the last cent, but not beyond")
    void whenALimitIsSet_thenPaymentsOverItAreDeclined() throws Exception {
        Card card = create(anna, "Everyday");

        assertThat(sendAndFollow(limit(card, "50"), anna)).contains("€0.00 of €50.00");
        // A declined payment has spent nothing
        assertThat(payAndSee(anna, card, "50.01")).isEqualTo("Over the monthly limit");
        assertThat(payAndSee(anna, card, "30")).isNull();
        assertThat(payAndSee(anna, card, "20.01")).isEqualTo("Over the monthly limit");
        assertThat(payAndSee(anna, card, "20")).isNull();
        assertThat(payAndSee(anna, card, "0.01")).isEqualTo("Over the monthly limit");

        assertThat(page("/cards", anna)).contains("€50.00 of €50.00", "The limit is reached");
        assertBalance(anna, "50.00");
    }

    @Test
    @DisplayName("Only this month and this card count")
    void whenMoneyWasSpentLastMonth_orWithAnotherCard_thenItDoesNotCount() throws Exception {
        Card card = create(anna, "Everyday");
        Card other = create(anna, "Other");
        send(limit(card, "10"), anna);

        send(pay(card, "10"), anna);
        Transaction payment = latest(anna);
        send(pay(other, "10"), anna);
        assertThat(payAndSee(anna, card, "10")).isEqualTo("Over the monthly limit");

        LocalDateTime firstOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        transactionService.getById(payment.getId()).setCreatedOn(firstOfMonth);
        assertThat(payAndSee(anna, card, "10")).isEqualTo("Over the monthly limit");

        transactionService.getById(payment.getId()).setCreatedOn(firstOfMonth.minusSeconds(1));
        assertThat(payAndSee(anna, card, "10")).isNull();
    }

    @Test
    void whenTheLimitIsRemoved_thenThereIsNone() throws Exception {
        Card card = create(anna, "Everyday");
        send(limit(card, "5"), anna);

        String html = sendAndFollow(delete("/cards/" + card.getId() + "/limit"), anna);

        assertThat(html).contains("Everyday has no monthly limit any more.").doesNotContain("of €5.00");
        assertThat(payAndSee(anna, card, "50")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-5", "abc", "0.005"})
    void whenALimitMakesNoSense_thenTheOldOneStays(String amount) throws Exception {
        Card card = create(anna, "Everyday");
        send(limit(card, "25"), anna);

        assertThat(sendAndFollow(limit(card, amount), anna))
                .contains("Enter an amount", "id=\"limit-" + card.getId() + "\"", "data-open-now=\"true\"");
        assertThat(card(anna, "Everyday").getMonthlyLimit()).isEqualByComparingTo("25.00");
    }

    /* ------------------------------------------------------------- single use */

    @Test
    @DisplayName("A single-use card works for one payment and never again")
    void whenASingleUseCardHasPaid_thenItIsUsedUp() throws Exception {
        Card card = createForOnePayment(anna, "Online shop");

        // Not used up by a payment that did not go through
        assertThat(payAndSee(anna, card, "500")).isEqualTo("Not enough funds");
        assertThat(payAndSee(anna, card, "15")).isNull();
        assertThat(payAndSee(anna, card, "15")).isEqualTo("Card was already used");
        assertBalance(anna, "85.00");

        // Freezing and unfreezing is no way around it
        assertThat(sendAndFollow(freeze(card, true), anna)).contains("Online shop was already used.");
        assertThat(sendAndFollow(freeze(card, false), anna)).contains("Online shop was already used.");
        assertThat(card(anna, "Online shop").getStatus()).isEqualTo(CardStatus.USED);
        assertThat(payAndSee(anna, card, "15")).isEqualTo("Card was already used");
    }

    @Test
    @DisplayName("A used card leaves its place in the plan to a new one")
    void whenACardIsUsedUp_thenAnotherCanBeCreated() throws Exception {
        Card first = createForOnePayment(boris, "Online shop");
        assertThat(page("/cards", boris)).contains("1 card in use.").doesNotContain("data-open=\"new-card\"");

        send(pay(first, "5"), boris);

        assertThat(page("/cards", boris)).contains("No cards in use.", "data-open=\"new-card\"");
        create(boris, "Another");
        assertThat(cardService.getAll(boris.getId())).extracting(Card::getName)
                .containsExactly("Another", "Online shop");
    }

    /* --------------------------------------------------------------- deleting */

    @Test
    @DisplayName("What a deleted card has paid still says which card it was")
    void whenACardIsDeleted_thenItsPaymentsStay() throws Exception {
        Card card = create(boris, "Everyday");
        send(pay(card, "5"), boris);
        Transaction payment = latest(boris);

        String html = sendAndFollow(delete("/cards/" + card.getId()), boris);

        assertThat(html).contains("Everyday is deleted.", "data-open=\"new-card\"")
                .doesNotContain(card.getId().toString());
        assertThat(page("/transactions/" + payment.getId(), boris))
                .contains("Everyday •• " + card.getLastFour(), "-€5.00");
        assertThat(send(pay(card, "5"), boris).getResponse().getStatus()).isEqualTo(404);
    }

    /* ------------------------------------------------------- somebody else's */

    @Test
    @DisplayName("Cards and wallets of other users answer as if they did not exist")
    void whenItBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        Card card = create(anna, "Everyday");
        send(limit(card, "25"), anna);

        for (MockHttpServletRequestBuilder request : List.of(
                newCard(walletOf(anna), "Mine now"), pay(card, "5"), limit(card, "900"), freeze(card, true),
                delete("/cards/" + card.getId() + "/limit"), delete("/cards/" + card.getId()))) {
            assertThat(send(request, boris).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(page("/cards", boris)).doesNotContain(card.getId().toString());
        assertThat(cardService.getAll(boris.getId())).isEmpty();
        assertThat(card(anna, "Everyday").getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(anna, "Everyday").getMonthlyLimit()).isEqualByComparingTo("25.00");
        assertBalance(anna, "100.00");
        assertThat(transactionService.getAllByUserId(boris.getId())).isEmpty();
    }

    /* ----------------------------------------------------------- other pages */

    @Test
    void whenThePlansAreCompared_thenTheySayHowManyCardsTheyInclude() throws Exception {
        assertThat(page("/subscriptions", anna))
                .contains("1 virtual card<", "Up to 3 virtual cards", "Up to 10 virtual cards");
    }
}
