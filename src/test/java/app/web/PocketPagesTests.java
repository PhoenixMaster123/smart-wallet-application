package app.web;

import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@DisplayName("Pockets")
class PocketPagesTests extends SignedInPages {

    private static final LocalDate IN_A_YEAR = LocalDate.now().plusYears(1);

    @Autowired
    private PocketService pocketService;

    @Autowired
    private TransactionService transactionService;

    /** With €100.00 in Vault Zero. */
    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("80.00"));
        anna = reload(anna);
    }

    private static MockHttpServletRequestBuilder newPocket(Wallet wallet, String name) {
        return post("/pockets").param("name", name).param("wallet", wallet.getId().toString());
    }

    private static MockHttpServletRequestBuilder edit(Pocket pocket, String name, String target, String date) {
        return put("/pockets/" + pocket.getId()).param("name", name)
                .param("targetAmount", target).param("targetDate", date);
    }

    private static MockHttpServletRequestBuilder moveIn(Pocket pocket, String amount) {
        return post("/pockets/" + pocket.getId() + "/deposits").param("amount", amount);
    }

    private static MockHttpServletRequestBuilder takeOut(Pocket pocket, String amount) {
        return post("/pockets/" + pocket.getId() + "/withdrawals").param("amount", amount);
    }

    private static MockHttpServletRequestBuilder close(Pocket pocket) {
        return delete("/pockets/" + pocket.getId());
    }

    private Pocket pocket(User owner, String name) {
        forget();
        return pocketService.getAll(owner.getId()).stream()
                .filter(pocket -> pocket.getName().equals(name)).findFirst().orElseThrow();
    }

    private Pocket create(User owner, String name) throws Exception {
        send(newPocket(walletOf(owner), name), owner);
        return pocket(owner, name);
    }

    private void assertMoney(User owner, String inWallet, String inPocket) {
        forget();
        assertThat(walletOf(reload(owner)).getBalance()).isEqualByComparingTo(inWallet);
        assertThat(pocketService.getAll(owner.getId())).extracting(Pocket::getBalance)
                .allSatisfy(balance -> assertThat(balance).isEqualByComparingTo(inPocket));
    }

    /* -------------------------------------------------------------- creating */

    @Test
    void whenAPocketIsCreated_thenItIsOnThePageAndEmpty() throws Exception {
        assertThat(page("/pockets", anna)).contains("Nothing put aside yet", "data-open=\"new-pocket\"");

        String html = sendAndFollow(newPocket(walletOf(anna), " Holiday ").param("targetAmount", "600")
                .param("targetDate", IN_A_YEAR.toString()), anna);

        Pocket pocket = pocket(anna, "Holiday");
        assertThat(pocket.getBalance()).isZero();
        assertThat(pocket.getTargetDate()).isEqualTo(IN_A_YEAR);
        assertThat(html).contains("Holiday is ready. Move some money into it.", "0% of €600.00",
                "€600.00 to go by ", ", or €50.00 a month.").doesNotContain("Nothing put aside yet");
    }

    @Test
    @DisplayName("Target and date can be left out")
    void whenThereIsOnlyAName_thenThatIsEnough() throws Exception {
        String html = sendAndFollow(newPocket(walletOf(anna), "Rainy day")
                .param("targetAmount", "").param("targetDate", ""), anna);

        assertThat(html).contains("Rainy day").doesNotContain(" to go", "% of");
        assertThat(pocket(anna, "Rainy day").getTargetAmount()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'  '|600|2099-01-01|Give the pocket a name",
            "A name with thirty-one letters.|600|2099-01-01|Use at most 30 characters",
            "Holiday|0|2099-01-01|Enter an amount above zero",
            "Holiday|-5|2099-01-01|Enter an amount above zero",
            "Holiday|0.005|2099-01-01|two decimals",
            "Holiday|abc|2099-01-01|Enter an amount like 12.50",
            "Holiday|600|2020-01-01|Choose a day in the future",
            "Holiday|600|tomorrow|Enter a date"
    })
    void whenSomethingMakesNoSense_thenTheDialogOpensAgainAndSaysWhat(String name, String target, String date,
                                                                      String reason) throws Exception {
        String html = sendAndFollow(newPocket(walletOf(anna), name)
                .param("targetAmount", target).param("targetDate", date), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(pocketService.getAll(anna.getId())).isEmpty();
    }

    @Test
    void whenTheDateIsToday_thenThatIsTooLate() throws Exception {
        assertThat(sendAndFollow(newPocket(walletOf(anna), "Holiday")
                .param("targetDate", LocalDate.now().toString()), anna)).contains("Choose a day in the future");
    }

    @Test
    void whenNoWalletIsChosen_orAFrozenOne_thenTheDialogSaysSo() throws Exception {
        assertThat(sendAndFollow(post("/pockets").param("name", "Holiday"), anna)).contains("Choose a wallet");

        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        assertThat(sendAndFollow(newPocket(walletOf(anna), "Holiday"), anna))
                .contains("Vault Zero is frozen. Unfreeze it first.");
        assertThat(pocketService.getAll(anna.getId())).isEmpty();
    }

    @Test
    void whenANameHasMarkup_thenItIsShownAsItIs() throws Exception {
        assertThat(sendAndFollow(newPocket(walletOf(anna), "<b>Mine</b>"), anna))
                .contains("&lt;b&gt;Mine&lt;/b&gt;").doesNotContain("<b>Mine</b>");
    }

    /* ---------------------------------------------------------- moving money */

    @Test
    @DisplayName("Money in a pocket is no longer in the wallet, and it was not spent")
    void whenMoneyIsMovedIn_thenItIsPutAside() throws Exception {
        Pocket pocket = create(anna, "Holiday");

        String html = sendAndFollow(moveIn(pocket, "30.50"), anna);

        assertThat(html).contains("€30.50 moved to Holiday.", "€30.50 put aside in 1 pocket");
        assertMoney(anna, "69.50", "30.50");
        assertThat(page("/transactions", anna)).contains("To Holiday", "Pocket, ", "-€30.50", "piggy-bank");
        assertThat(page("/analytics", anna)).doesNotContain("Pocket", "€30.50");
        assertThat(page("/wallets", anna)).contains("€30.50 more in pockets");
        assertThat(page("/home", anna)).contains("€69", ".50", "€30.50 more in pockets").doesNotContain("€100");
    }

    @Test
    void whenMoneyIsTakenOut_thenItIsBackInTheWallet() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30.50"), anna);

        String html = sendAndFollow(takeOut(pocket, "10.25"), anna);

        assertThat(html).contains("€10.25 moved back to Vault Zero.");
        assertMoney(anna, "79.75", "20.25");
        assertThat(page("/transactions", anna)).contains("From Holiday", "€10.25");
        assertThat(page("/analytics", anna)).doesNotContain("€10.25");
    }

    @Test
    @DisplayName("More than there is cannot be moved, in neither direction")
    void whenThereIsNotThatMuch_thenNothingMoves() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30"), anna);
        int entries = transactionService.getAllByUserId(anna.getId()).size();

        assertThat(sendAndFollow(moveIn(pocket, "70.01"), anna))
                .contains("There is not that much in Vault Zero", "id=\"in-" + pocket.getId() + "\"");
        assertThat(sendAndFollow(takeOut(pocket, "30.01"), anna))
                .contains("There is not that much in Holiday", "id=\"out-" + pocket.getId() + "\"");

        assertMoney(anna, "70.00", "30.00");
        assertThat(transactionService.getAllByUserId(anna.getId())).hasSize(entries);

        // To the last cent it works, there and back
        send(moveIn(pocket, "70"), anna);
        assertMoney(anna, "0.00", "100.00");
        send(takeOut(pocket, "100"), anna);
        assertMoney(anna, "100.00", "0.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"''|Enter an amount", "0|above zero", "-5|above zero", "0.005|two decimals"})
    void whenAnAmountMakesNoSense_thenNothingMoves(String amount, String reason) throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30"), anna);

        assertThat(sendAndFollow(moveIn(pocket, amount), anna)).contains(reason, "data-open-now=\"true\"");
        assertThat(sendAndFollow(takeOut(pocket, amount), anna)).contains(reason, "data-open-now=\"true\"");

        assertMoney(anna, "70.00", "30.00");
    }

    @Test
    @DisplayName("Wallet and pockets together always hold the same")
    void whenMoneyMovesManyTimes_thenTheSumStays() throws Exception {
        List<Pocket> pockets = List.of(create(anna, "Holiday"), create(anna, "Laptop"));
        Random random = new Random(7);

        for (int i = 0; i < 60; i++) {
            Pocket pocket = pockets.get(random.nextInt(2));
            String amount = BigDecimal.valueOf(random.nextInt(6000) + 1, 2).toPlainString();
            send(random.nextBoolean() ? moveIn(pocket, amount) : takeOut(pocket, amount), anna);

            forget();
            BigDecimal inPockets = pocketService.getAll(anna.getId()).stream()
                    .map(Pocket::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal inWallet = walletOf(reload(anna)).getBalance();
            assertThat(inWallet.add(inPockets)).isEqualByComparingTo("100.00");
            assertThat(inWallet).isNotNegative();
        }
        assertThat(transactionService.getAllByUserId(anna.getId())).hasSizeGreaterThan(20);
    }

    @Test
    void whenWalletsOrPocketsAreOpen_thenTheirTabIsMarked() throws Exception {
        assertThat(page("/wallets", anna)).contains("<a href=\"/wallets\" aria-current=\"page\">Wallets</a>",
                "<a href=\"/pockets\">Pockets</a>");
        assertThat(page("/pockets", anna)).contains("<a href=\"/pockets\" aria-current=\"page\">Pockets</a>",
                "<a href=\"/wallets\">Wallets</a>");
    }

    @Test
    void whenAWalletHasTwoPockets_thenTheyAreAddedUp() throws Exception {
        // Given
        send(moveIn(create(anna, "Holiday"), "10.25"), anna);
        send(moveIn(create(anna, "Rainy day"), "20.50"), anna);

        // Then
        assertThat(page("/wallets", anna)).contains("€30.75 more in pockets");
        assertThat(page("/home", anna)).contains("€30.75 more in pockets");
        assertThat(page("/pockets", anna)).contains("€30.75 put aside in 2 pockets");
    }

    @Test
    @DisplayName("A pocket has the currency of its wallet. The total is in euros")
    void whenTheWalletIsInDollars_thenSoIsThePocket() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD")).getId();
        walletService.topUp(anna, dollars, new BigDecimal("50.00"));
        anna = reload(anna);
        send(post("/pockets").param("name", "New York").param("wallet", dollars.toString()), anna);
        send(moveIn(pocket(anna, "New York"), "20"), anna);

        assertThat(page("/pockets", anna)).contains("$20", "€18.70 put aside in 1 pocket");
        assertThat(page("/wallets", anna)).contains("$20.00 more in pockets");
        assertThat(page("/home", anna)).contains("€18.70 more in pockets");
    }

    @Test
    @DisplayName("The page says how long an amount is: a long one has to be smaller to stay in its card")
    void whenAnAmountIsLong_thenThePageSaysHowLong() throws Exception {
        // Given
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID kronor = walletService.open(anna, "Kronor", Currency.getInstance("SEK")).getId();
        walletService.topUp(anna, kronor, new BigDecimal("2000.00"));
        anna = reload(anna);
        send(moveIn(create(anna, "Gift"), "20"), anna);
        send(post("/pockets").param("name", "Boat").param("wallet", kronor.toString()), anna);
        send(moveIn(pocket(anna, "Boat"), "1234.56"), anna);

        // Then
        assertThat(page("/pockets", anna)).contains("--length: " + "€20.00".length(),
                "--length: " + "SEK 1,234.56".length());
        assertThat(page("/wallets", anna)).contains("--length: " + "SEK 765.44".length());
    }

    @Test
    void whenTheTargetIsReached_thenItSaysSo() throws Exception {
        send(newPocket(walletOf(anna), "Gift").param("targetAmount", "40"), anna);
        Pocket pocket = pocket(anna, "Gift");

        assertThat(sendAndFollow(moveIn(pocket, "10"), anna)).contains("25% of €40.00", "€30.00 to go.");
        assertThat(sendAndFollow(moveIn(pocket, "30"), anna))
                .contains("100% of €40.00", "You have reached your target.").doesNotContain("to go");
    }

    /* --------------------------------------------------------- frozen wallet */

    @Test
    @DisplayName("With a frozen wallet the money stays where it is")
    void whenTheWalletIsFrozen_thenNothingMoves() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        Pocket empty = create(anna, "Laptop");
        send(moveIn(pocket, "30"), anna);
        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        for (MockHttpServletRequestBuilder request : List.of(
                moveIn(pocket, "5"), takeOut(pocket, "5"), close(pocket))) {
            assertThat(sendAndFollow(request, anna)).contains("Vault Zero is frozen. Unfreeze it first.");
        }
        assertThat(pocket(anna, "Holiday").getBalance()).isEqualByComparingTo("30.00");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("70.00");

        // Nothing has to move to close an empty one
        assertThat(sendAndFollow(close(empty), anna)).contains("Laptop is closed.");
    }

    /* ----------------------------------------------------- changing, closing */

    @Test
    void whenAPocketIsEdited_thenNameTargetAndDateChange() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30"), anna);

        String html = sendAndFollow(edit(pocket, "Summer", "300", IN_A_YEAR.toString()), anna);
        assertThat(html).contains("Summer is saved.", "10% of €300.00", "€270.00 to go by ");

        html = sendAndFollow(edit(pocket, "Summer", "", ""), anna);
        assertThat(html).doesNotContain("% of €300.00");
        assertThat(pocket(anna, "Summer").getTargetDate()).isNull();
        assertMoney(anna, "70.00", "30.00");
    }

    @Test
    @DisplayName("A date that has passed can stay, but no other date in the past can be chosen")
    void whenTheDateHasPassed_thenTheRestCanStillBeEdited() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        LocalDate yesterday = LocalDate.now().minusDays(1);
        pocket.setTargetDate(yesterday);

        assertThat(sendAndFollow(edit(pocket, "Summer", "300", yesterday.toString()), anna))
                .contains("Summer is saved.", "€300.00 to go. You wanted it by ").doesNotContain("a month");
        assertThat(sendAndFollow(edit(pocket, "Autumn", "300", yesterday.minusDays(1).toString()), anna))
                .contains("Choose a day in the future", "id=\"edit-" + pocket.getId() + "\"");
        assertThat(pocket(anna, "Summer").getTargetDate()).isEqualTo(yesterday);
    }

    @Test
    void whenAPocketIsClosed_thenItsMoneyReturns() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30"), anna);

        String html = sendAndFollow(close(pocket), anna);

        assertThat(html).contains("Holiday is closed. €30.00 went back to Vault Zero.", "Nothing put aside yet");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("100.00");
        assertThat(page("/transactions", anna)).contains("From Holiday");
        assertThat(send(close(pocket), anna).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void whenAnEmptyPocketIsClosed_thenNoMovementIsRecorded() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        List<Transaction> before = transactionService.getAllByUserId(anna.getId());

        assertThat(sendAndFollow(close(pocket), anna)).contains("Holiday is closed.").doesNotContain("went back");
        assertThat(transactionService.getAllByUserId(anna.getId())).hasSameSizeAs(before);
    }

    /* ------------------------------------------------------- somebody else's */

    @Test
    @DisplayName("Pockets and wallets of other users answer as if they did not exist")
    void whenItBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        Pocket pocket = create(anna, "Holiday");
        send(moveIn(pocket, "30"), anna);

        for (MockHttpServletRequestBuilder request : List.of(newPocket(walletOf(anna), "Mine now"),
                moveIn(pocket, "5"), takeOut(pocket, "5"), edit(pocket, "Mine", "", ""), close(pocket))) {
            assertThat(send(request, boris).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(page("/pockets", boris)).doesNotContain(pocket.getId().toString());
        assertThat(pocketService.getAll(boris.getId())).isEmpty();
        assertThat(pocket(anna, "Holiday").getBalance()).isEqualByComparingTo("30.00");
        assertMoney(anna, "70.00", "30.00");
    }
}
