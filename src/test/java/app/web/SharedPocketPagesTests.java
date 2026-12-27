package app.web;

import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.model.SharedPocket;
import app.pocket.service.PocketService;
import app.pocket.service.SharedPocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.PocketRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Anna has put €30.00 into Holiday and still has €70.00. The others begin with €20.00. */
@DisplayName("Pockets to save in together")
class SharedPocketPagesTests extends SignedInPages {

    /** The day of the exchange rates in the tests. */
    private static final String RATES_DATE = "2026-12-24";

    @Autowired
    private PocketService pocketService;

    @Autowired
    private SharedPocketService sharedPocketService;

    @Autowired
    private TransactionService transactionService;

    private User anna;

    private User boris;

    private User clara;

    private Pocket holiday;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        clara = register("clara_m");
        anna = register("anna2026");
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("80.00"));
        holiday = pocketService.create(anna, PocketRequest.builder().name("Holiday")
                .wallet(walletOf(anna).getId()).targetAmount(new BigDecimal("600")).build());
        pocketService.moveIn(anna, holiday.getId(), new BigDecimal("30.00"));
        forget();
        anna = reload(anna);
    }

    /* ------------------------------------------------------------- requests */

    private MockHttpServletRequestBuilder invite(String username) {
        return post("/pockets/" + holiday.getId() + "/members").param("username", username);
    }

    private MockHttpServletRequestBuilder remove(User person) {
        return delete("/pockets/" + holiday.getId() + "/members/" + member(person).getId());
    }

    private MockHttpServletRequestBuilder join() {
        return put("/pockets/" + holiday.getId() + "/membership");
    }

    private MockHttpServletRequestBuilder decline() {
        return delete("/pockets/" + holiday.getId() + "/invitation");
    }

    private MockHttpServletRequestBuilder leave() {
        return delete("/pockets/" + holiday.getId() + "/membership");
    }

    private MockHttpServletRequestBuilder add(Wallet from, String amount) {
        return post("/pockets/" + holiday.getId() + "/contributions").param("amount", amount)
                .param("wallet", from.getId().toString()).param("ratesDate", RATES_DATE);
    }

    private MockHttpServletRequestBuilder takeOut(String amount) {
        return post("/pockets/" + holiday.getId() + "/withdrawals").param("amount", amount);
    }

    private MockHttpServletRequestBuilder close() {
        return delete("/pockets/" + holiday.getId());
    }

    /* -------------------------------------------------------------- helpers */

    private void letJoin(User person) throws Exception {
        send(invite(person.getUsername()), anna);
        send(join(), person);
    }

    private void letAdd(User person, String amount) throws Exception {
        send(add(walletOf(person), amount), person);
    }

    private SharedPocket shared() {
        forget();
        List<Pocket> pockets = pocketService.getAll(anna.getId());
        return sharedPocketService.getShared(pockets).get(holiday.getId());
    }

    private PocketMember member(User person) {
        return shared().members().stream()
                .filter(member -> member.getPerson().getId().equals(person.getId())).findFirst().orElseThrow();
    }

    private BigDecimal inHoliday() {
        return shared().pocket().getBalance();
    }

    private BigDecimal inWallet(User person) {
        return walletOf(reload(person)).getBalance();
    }

    private List<Transaction> movements(User person) {
        forget();
        return transactionService.getLatestByUserId(person.getId(), 50);
    }

    private String pockets(User person) throws Exception {
        return text(page("/pockets", person));
    }

    /** What somebody reads there, on one line. */
    private static String text(String html) {
        // A balance is set in two sizes
        return html.replace("<span class=\"minor\">", "").replaceAll("(?s)<(script|style|svg).*?</\\1>", " ")
                .replaceAll("(?<=\\d)</span>(?=\\.\\d\\d)", "").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
    }

    /* ----------------------------------------------------------- invitations */

    @Test
    @DisplayName("Whoever is invited reads what that means before they join, but not yet what is in the pocket")
    void whenSomebodyIsInvited_thenTheyReadWhatItMeans() throws Exception {
        assertThat(text(sendAndFollow(invite(" boris99 "), anna)))
                .contains("boris99 is invited to Holiday.", "Saving together", "boris99 Invited");

        assertThat(pockets(boris)).contains("Invitations", "Holiday", "anna2026 invites you to save together",
                        "Target: €600.00", "Everybody in it sees who has added how much.",
                        "Only the person who has made it can take money out and close it.", "Join", "Decline")
                .doesNotContain("€30.00", "Pockets of others");
        assertThat(pockets(clara)).doesNotContain("Holiday", "Invitations");
    }

    @Test
    void whenTheyJoin_thenBothSeeWhatIsInIt_andFromWhom() throws Exception {
        send(invite("boris99"), anna);

        assertThat(text(sendAndFollow(join(), boris))).contains("You save for Holiday with anna2026 now.",
                        "Pockets of others", "Of anna2026", "€30.00", "5% of €600.00", "€570.00 to go.",
                        "Who has added how much", "anna2026 €30.00", "You €0.00",
                        "Only anna2026 can take money out and close it.")
                .doesNotContain("Invitations");
        assertThat(pockets(anna)).contains("You €30.00", "boris99 €0.00").doesNotContain("Invited");
    }

    @Test
    @DisplayName("Joining twice, for example with a double click, is no mistake")
    void whenTheyJoinTwice_thenTheyAreStillInIt() throws Exception {
        letJoin(boris);

        assertThat(text(sendAndFollow(join(), boris))).contains("You save for Holiday with anna2026 now.");

        assertThat(shared().members()).hasSize(1);
    }

    @Test
    void whenTheyDecline_thenNobodySeesAnythingOfItAnyMore() throws Exception {
        send(invite("boris99"), anna);

        assertThat(text(sendAndFollow(decline(), boris))).contains("You declined the invitation to Holiday.")
                .doesNotContain("Invitations", "Pockets of others");

        assertThat(shared().members()).isEmpty();
        assertThat(pockets(anna)).doesNotContain("boris99", "Saving together");
    }

    @Test
    void whenTheInvitationIsWithdrawn_thenNobodyCanJoin() throws Exception {
        send(invite("boris99"), anna);
        assertThat(pockets(anna)).contains("Withdraw the invitation to boris99?");

        assertThat(text(sendAndFollow(remove(boris), anna)))
                .contains("The invitation to boris99 is withdrawn.").doesNotContain("Saving together");

        assertThat(text(sendAndFollow(join(), boris))).contains("This invitation is no longer open.")
                .doesNotContain("Pockets of others");
        assertThat(shared().members()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|Enter the username of the person you want to invite",
            "nobody_here|Nobody here is called nobody_here. Check the spelling.",
            "anna2026|This is your own username. Enter somebody else&#39;s.",
            "boris99|boris99 is already invited.",
            "clara_m|clara_m already saves with you."
    })
    void whenSomebodyCannotBeInvited_thenTheDialogSaysWhy(String username, String reason) throws Exception {
        send(invite("boris99"), anna);
        letJoin(clara);

        String html = sendAndFollow(invite(username), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(shared().members()).hasSize(2);
    }

    @Test
    void whenTheAccountIsDeactivated_thenNobodyIsInvited() throws Exception {
        userService.switchStatus(boris.getId());

        assertThat(sendAndFollow(invite("boris99"), anna))
                .contains("Payments with boris99 are not possible at the moment.");

        assertThat(shared().members()).isEmpty();
    }

    @Test
    @DisplayName("Ten people save in one pocket at most. Those who have left do not count")
    void whenThePocketIsFull_thenNobodyElseIsInvited() throws Exception {
        letJoin(boris);
        letAdd(boris, "1");
        for (int i = 0; i < 8; i++) {
            send(invite(register("friend_" + i).getUsername()), anna);
        }

        assertThat(sendAndFollow(invite("clara_m"), anna)).contains("Ten people can save in one pocket at most.");
        send(leave(), boris);

        assertThat(text(sendAndFollow(invite("clara_m"), anna))).contains("clara_m is invited to Holiday.");
    }

    /* ---------------------------------------------------------- adding money */

    @Test
    @DisplayName("What somebody adds belongs to the person who has made the pocket, and counts for nobody else")
    void whenAMemberAddsMoney_thenItCountsForOnePersonOnly() throws Exception {
        letJoin(boris);

        assertThat(text(sendAndFollow(add(walletOf(boris), "5"), boris)))
                .contains("€5.00 added to Holiday.", "€35.00", "You €5.00", "Nothing put aside yet")
                .doesNotContain("put aside in 1 pocket");

        assertThat(inHoliday()).isEqualByComparingTo("35.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("70.00");
        assertThat(pockets(anna)).contains("You €30.00", "boris99 €5.00", "€35.00 put aside in 1 pocket.");
    }

    @Test
    @DisplayName("In the activity it is a transfer to that person, who then puts it into the pocket")
    void whenAMemberAddsMoney_thenTheActivityOfBothExplainsIt() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");

        assertThat(movements(boris)).first().satisfies(sent -> {
            assertThat(sent.getType()).isEqualTo(TransactionType.WITHDRAWAL);
            assertThat(sent.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
            assertThat(sent.getCounterparty()).isEqualTo("anna2026");
            assertThat(sent.getNote()).isEqualTo("For Holiday");
        });
        assertThat(movements(anna).subList(0, 2)).extracting(Transaction::getCategory, Transaction::getType,
                        Transaction::getCounterparty, movement -> movement.getAmount().toPlainString())
                .containsExactlyInAnyOrder(
                        tuple(TransactionCategory.TRANSFER, TransactionType.DEPOSIT, "boris99", "5.00"),
                        tuple(TransactionCategory.POCKET, TransactionType.WITHDRAWAL, "Holiday", "5.00"));
        assertThat(movements(anna)).filteredOn(movement -> movement.getCategory() == TransactionCategory.POCKET)
                .extracting(movement -> movement.getBalanceLeft().toPlainString()).contains("70.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "20.01|There is not that much in Vault Zero",
            "0|Enter an amount above zero",
            "''|Enter an amount",
            "1.005|two decimals"
    })
    void whenTheAmountIsNotPossible_thenNothingMoves(String amount, String reason) throws Exception {
        letJoin(boris);

        assertThat(sendAndFollow(add(walletOf(boris), amount), boris)).contains(reason, "data-open-now=\"true\"");

        assertThat(inHoliday()).isEqualByComparingTo("30.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
    }

    @Test
    void whenNoWalletIsChosen_orThatOfSomebodyElse_thenNothingMoves() throws Exception {
        letJoin(boris);

        assertThat(sendAndFollow(add(walletOf(boris), "5").param("wallet", ""), boris)).contains("€5.00 added");
        assertThat(sendAndFollow(post("/pockets/" + holiday.getId() + "/contributions").param("amount", "5"), boris))
                .contains("Choose a wallet");
        assertThat(send(add(walletOf(clara), "5"), boris).getResponse().getStatus()).isEqualTo(404);

        assertThat(inHoliday()).isEqualByComparingTo("35.00");
        assertThat(inWallet(clara)).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("Exactly the amount arrives, whatever that takes from a wallet in another currency")
    void whenTheWalletHasAnotherCurrency_thenThePocketGetsWhatWasTyped() throws Exception {
        boris = switchTo(SubscriptionType.PREMIUM, boris);
        Wallet dollars = walletService.open(boris, "New York", Currency.getInstance("USD"));
        walletService.topUp(boris, dollars.getId(), new BigDecimal("50"));
        letJoin(boris);
        assertThat(pockets(boris)).contains("New York, $50.00", "Amount in EUR",
                "From a wallet in another currency you pay at 1 EUR = 1.0695 USD.");
        assertThat(pockets(anna)).doesNotContain("another currency");

        send(add(dollars, "10"), boris);

        assertThat(inHoliday()).isEqualByComparingTo("40.00");
        assertThat(walletService.getOwn(reload(boris), dollars.getId()).getBalance()).isEqualByComparingTo("39.30");
        assertThat(member(boris).getAdded()).isEqualByComparingTo("10.00");

        assertThat(sendAndFollow(post("/pockets/" + holiday.getId() + "/contributions").param("amount", "10")
                .param("wallet", dollars.getId().toString()).param("ratesDate", "2026-12-23"), boris))
                .contains("The exchange rate has changed.");
        assertThat(inHoliday()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("The dialog says whose money it is from then on, before anything is added")
    void whenTheDialogIsOpen_thenItSaysWhoCanTakeItOut() throws Exception {
        letJoin(boris);

        assertThat(pockets(boris)).contains("Add money to Holiday", "Only anna2026 can take it out again. "
                + "If the pocket is closed, you get back what is left of yours.");
    }

    @Test
    @DisplayName("Without a wallet that can take it, nothing can be added. Why that is stays with its owner")
    void whenTheWalletOfThePocketIsFrozen_thenNobodyAddsAnything() throws Exception {
        letJoin(boris);
        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        forget();

        assertThat(page("/pockets", boris)).contains("Nothing can be added at the moment.")
                .doesNotContain("Add money", "frozen");
        assertThat(sendAndFollow(add(walletOf(boris), "5"), boris))
                .contains("Nothing can be added to Holiday at the moment.");

        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(inHoliday()).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("What fills the pocket by itself comes from its owner")
    void whenTheOwnerAddsSomething_thenItCountsAsTheirs() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");

        pocketService.moveIn(anna, holiday.getId(), new BigDecimal("12.50"));

        assertThat(shared().getAddedByOwner()).isEqualByComparingTo("42.50");
        assertThat(pockets(anna)).contains("You €42.50", "boris99 €5.00");
        assertThat(pockets(boris)).contains("anna2026 €42.50", "You €5.00");
    }

    /* --------------------------------------------------- who may do what */

    @Test
    @DisplayName("Only its owner takes money out, closes it, changes it or lets others in")
    void whenAMemberTriesMore_thenThePocketIsNotFound() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        letJoin(clara);
        UUID ofBoris = member(boris).getId();
        String url = "/pockets/" + holiday.getId();
        assertThat(page("/pockets", anna)).contains("Remove boris99", "Remove clara_m", "Take out");
        assertThat(page("/pockets", clara)).doesNotContain("Remove", "Take out");

        for (MockHttpServletRequestBuilder request : List.of(takeOut("1"), close(), invite("clara_m"),
                put(url).param("name", "Mine"), delete(url + "/members/" + ofBoris),
                patch(url + "/round-ups").param("on", "true"), delete(url + "/saving"),
                post(url + "/deposits").param("amount", "1"))) {
            assertThat(send(request, boris).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(inHoliday()).isEqualByComparingTo("35.00");
        assertThat(shared().members()).hasSize(2);
    }

    @Test
    @DisplayName("Without having joined, a pocket answers like one that does not exist")
    void whenSomebodyIsNotInIt_thenNothingIsPossible() throws Exception {
        send(invite("boris99"), anna);
        UUID none = UUID.randomUUID();

        for (User person : List.of(boris, clara, anna)) {
            assertThat(sendAndFollow(add(walletOf(person), "5"), person)).contains("You are not in this pocket.");
        }
        for (MockHttpServletRequestBuilder request : List.of(join(), decline(),
                put("/pockets/" + none + "/membership"), delete("/pockets/" + none + "/invitation"))) {
            assertThat(sendAndFollow(request, clara)).contains("This invitation is no longer open.");
        }
        for (MockHttpServletRequestBuilder request : List.of(leave(), delete("/pockets/" + none + "/membership"))) {
            assertThat(sendAndFollow(request, clara)).contains("You are not in this pocket.");
        }
        // Joined is not invited, and the other way round
        assertThat(sendAndFollow(leave(), boris)).contains("You are not in this pocket.");
        send(join(), boris);
        assertThat(sendAndFollow(decline(), boris)).contains("This invitation is no longer open.");
        assertThat(shared().members()).hasSize(1);

        assertThat(inHoliday()).isEqualByComparingTo("30.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
    }

    @Test
    void whenThePersonIsInAnotherPocket_thenTheyAreNotRemovedThroughThisOne() throws Exception {
        letJoin(boris);
        Pocket other = pocketService.create(anna, PocketRequest.builder().name("Other")
                .wallet(walletOf(anna).getId()).build());
        UUID ofBoris = member(boris).getId();

        assertThat(send(delete("/pockets/" + other.getId() + "/members/" + ofBoris), anna)
                .getResponse().getStatus()).isEqualTo(404);

        assertThat(shared().members()).hasSize(1);
    }

    /* ----------------------------------------------------- taking money out */

    @Test
    @DisplayName("What the owner has added is used first. Everybody sees how much was taken out")
    void whenTheOwnerTakesOutTheirOwnPart_thenThatOfTheOthersStays() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        assertThat(pockets(anna)).contains("€5.00 of it is from others. What you have added is used first.");

        send(takeOut("30"), anna);

        assertThat(member(boris).getRemaining()).isEqualByComparingTo("5.00");
        assertThat(pockets(anna)).contains("You €30.00", "boris99 €5.00", "Taken out by you -€30.00")
                .doesNotContain("still in it");
        assertThat(pockets(boris)).contains("anna2026 €30.00", "You €5.00", "Taken out by anna2026 -€30.00");
    }

    @Test
    @DisplayName("What was taken out before anybody else was in it is nobody else's business")
    void whenSomethingWasTakenOutBefore_thenTheListBeginsWithWhatIsInIt() throws Exception {
        send(takeOut("10"), anna);

        letJoin(boris);

        assertThat(pockets(boris)).contains("anna2026 €20.00").doesNotContain("Taken out", "€30.00");
    }

    @Test
    @DisplayName("If the owner takes out more than their own part, the others share that by how much they have in it")
    void whenTheOwnerTakesOutMore_thenTheOthersShareIt() throws Exception {
        letJoin(boris);
        letJoin(clara);
        letAdd(boris, "5");
        letAdd(clara, "10");

        send(takeOut("36"), anna);

        assertThat(inHoliday()).isEqualByComparingTo("9.00");
        assertThat(member(boris).getRemaining()).isEqualByComparingTo("3.00");
        assertThat(member(clara).getRemaining()).isEqualByComparingTo("6.00");
        assertThat(pockets(boris)).contains("You €3.00 still in it €5.00", "clara_m €6.00 still in it €10.00",
                "Taken out by anna2026 -€36.00");
    }

    /* ------------------------------------------------------------- closing */

    @Test
    @DisplayName("If the pocket is closed, everybody gets back what is left of theirs")
    void whenThePocketIsClosed_thenNobodyLosesTheirMoney() throws Exception {
        letJoin(boris);
        letJoin(clara);
        letAdd(boris, "5");
        letAdd(clara, "10");
        assertThat(pockets(anna))
                .contains("€30.00 goes back to Vault Zero, €5.00 to boris99 and €10.00 to clara_m.");

        assertThat(text(sendAndFollow(close(), anna))).contains("Holiday is closed. "
                + "€30.00 went back to Vault Zero, €5.00 to boris99 and €10.00 to clara_m.");

        assertThat(inWallet(anna)).isEqualByComparingTo("100.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(inWallet(clara)).isEqualByComparingTo("20.00");
        assertThat(movements(clara)).first().satisfies(back -> {
            assertThat(back.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
            assertThat(back.getCounterparty()).isEqualTo("anna2026");
            assertThat(back.getNote()).isEqualTo("From Holiday");
        });
        assertThat(pockets(boris)).doesNotContain("Holiday");
        assertThat(pocketService.getAll(anna.getId())).isEmpty();
    }

    @Test
    void whenOnlyTheMoneyOfOthersIsInIt_thenTheOwnerGetsNothing() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        send(takeOut("32"), anna);

        assertThat(text(sendAndFollow(close(), anna))).contains("Holiday is closed. €3.00 went back to boris99.");

        assertThat(inWallet(anna)).isEqualByComparingTo("102.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("18.00");
    }

    @Test
    @DisplayName("While somebody cannot get theirs back, the pocket stays open")
    void whenSomebodyCannotReceiveTheirPart_thenNothingMoves() throws Exception {
        letJoin(boris);
        letJoin(clara);
        letAdd(boris, "5");
        letAdd(clara, "10");
        walletService.setFrozen(clara, walletOf(clara).getId(), true);
        forget();

        for (MockHttpServletRequestBuilder request : List.of(close(), remove(clara))) {
            assertThat(text(sendAndFollow(request, anna))).contains("clara_m cannot get their money back at the "
                    + "moment, so nothing has changed. Try it again later, or take it out and settle it with them.");
        }

        assertThat(inHoliday()).isEqualByComparingTo("45.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("70.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
        assertThat(movements(boris)).hasSize(1);
    }

    @Test
    @DisplayName("Somebody whose wallet has another currency gets back what their part is worth")
    void whenTheOtherWalletHasAnotherCurrency_thenTheirPartIsConverted() throws Exception {
        boris = switchTo(SubscriptionType.PREMIUM, boris);
        Wallet dollars = walletService.open(boris, "New York", Currency.getInstance("USD"));
        walletService.topUp(boris, dollars.getId(), new BigDecimal("50"));
        walletService.makeMain(boris, dollars.getId());
        letJoin(boris);
        send(add(dollars, "10"), boris);
        walletService.setFrozen(boris, reload(boris).getWallets().stream()
                .filter(wallet -> !wallet.getId().equals(dollars.getId())).findFirst().orElseThrow().getId(), true);

        send(close(), anna);

        // €10.00 at 1.0695, rounded down
        assertThat(walletService.getOwn(reload(boris), dollars.getId()).getBalance()).isEqualByComparingTo("49.99");
        assertThat(inWallet(anna)).isEqualByComparingTo("100.00");
    }

    @Test
    void whenThePocketWasNeverShared_thenItIsClosedAsBefore() throws Exception {
        assertThat(pockets(anna)).contains("Save together", "€30.00 goes back to Vault Zero.")
                .doesNotContain("Saving together", "is from others", "Taken out by");

        assertThat(text(sendAndFollow(close(), anna))).contains("Holiday is closed. €30.00 went back to Vault Zero.");
    }

    /* ---------------------------------------------- leaving, being removed */

    @Test
    @DisplayName("Whoever leaves knows that their money stays, and still gets it when the pocket is closed")
    void whenAMemberLeaves_thenTheirMoneyIsNotForgotten() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        assertThat(pockets(boris)).contains("Leave Holiday?",
                "Your €5.00 stays in it. You get back what is left of it when anna2026 closes the pocket "
                        + "or removes you.");

        assertThat(text(sendAndFollow(leave(), boris))).contains("You have left Holiday.")
                .doesNotContain("Pockets of others", "€35.00");
        assertThat(pockets(anna)).contains("boris99 Has left €5.00");
        assertThat(sendAndFollow(add(walletOf(boris), "5"), boris)).contains("You are not in this pocket.");
        assertThat(sendAndFollow(join(), boris)).contains("This invitation is no longer open.");

        send(close(), anna);

        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
    }

    @Test
    void whenSomebodyLeavesWithoutHavingAddedAnything_thenNothingReminds_ofThem() throws Exception {
        letJoin(boris);
        assertThat(pockets(boris)).contains("There is nothing of yours in it.");

        send(leave(), boris);

        assertThat(shared().members()).isEmpty();
    }

    @Test
    @DisplayName("Somebody who is removed gets back what is left of their money")
    void whenAMemberIsRemoved_thenTheyGetTheirMoneyBack() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        assertThat(pockets(anna)).contains("Save for Holiday without boris99?", "€5.00 goes back to boris99.");

        assertThat(text(sendAndFollow(remove(boris), anna)))
                .contains("boris99 no longer saves with you. €5.00 went back to them.");

        assertThat(inHoliday()).isEqualByComparingTo("30.00");
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("70.00");
        assertThat(shared().members()).isEmpty();
        assertThat(pockets(boris)).doesNotContain("Holiday");
    }

    @Test
    @DisplayName("What was used of their money stays on the list, so that the sums still add up")
    void whenAPartWasUsed_thenTheListStillAddsUp() throws Exception {
        letJoin(boris);
        letJoin(clara);
        letAdd(boris, "10");
        letAdd(clara, "10");
        send(takeOut("38"), anna);

        assertThat(text(sendAndFollow(remove(boris), anna))).contains("€6.00 went back to them.");

        SharedPocket after = shared();
        assertThat(member(boris).getAdded()).isEqualByComparingTo("4.00");
        assertThat(member(boris).getRemaining()).isZero();
        assertThat(after.getAddedByOwner()).isEqualByComparingTo("30.00");
        assertThat(after.pocket().getBalance()).isEqualByComparingTo("6.00");
        assertThat(pockets(anna)).contains("You €30.00", "boris99 Has left €4.00",
                "clara_m €6.00 still in it €10.00", "Taken out by you -€38.00");
    }

    @Test
    @DisplayName("If the owner has used all of it, that is what the list says")
    void whenNothingIsLeftOfAPart_thenTheListSaysSo() throws Exception {
        letJoin(boris);
        letJoin(clara);
        letAdd(boris, "5");
        send(takeOut("35"), anna);

        assertThat(pockets(boris)).contains("You All of it was used €5.00", "clara_m €0.00",
                "There is nothing of yours in it.");
        assertThat(pockets(anna)).contains("boris99 All of it was used €5.00", "There is nothing of theirs in it.")
                .doesNotContain("goes back to boris99");
        assertThat(text(sendAndFollow(close(), anna))).contains("Holiday is closed.").doesNotContain("went back");

        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
    }

    @Test
    void whenSomebodyHasLeft_thenTheOwnerCanGiveTheirMoneyBack() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        send(leave(), boris);
        assertThat(pockets(anna)).contains("Give boris99 their money back?", "€5.00 goes back to boris99.");

        assertThat(text(sendAndFollow(remove(boris), anna))).contains("€5.00 went back to boris99.");

        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(inHoliday()).isEqualByComparingTo("30.00");
        assertThat(shared().members()).isEmpty();
    }

    @Test
    void whenSomebodyComesBack_thenWhatTheyHaveAddedStillCounts() throws Exception {
        letJoin(boris);
        letAdd(boris, "5");
        send(leave(), boris);

        send(invite("boris99"), anna);
        assertThat(pockets(boris)).contains("anna2026 invites you to save together").doesNotContain("€35.00");
        send(decline(), boris);
        assertThat(member(boris).getRemaining()).isEqualByComparingTo("5.00");
        assertThat(pockets(anna)).contains("boris99 Has left €5.00");

        letJoin(boris);
        letAdd(boris, "2.50");

        assertThat(member(boris).getAdded()).isEqualByComparingTo("7.50");
        assertThat(pockets(boris)).contains("You €7.50");
    }

    @Test
    void whenTheNameHasMarkup_thenTheOthersSeeItAsItIs() throws Exception {
        send(put("/pockets/" + holiday.getId()).param("name", "<b>Rome</b>"), anna);
        send(invite("boris99"), anna);
        assertThat(page("/pockets", boris)).contains("&lt;b&gt;Rome&lt;/b&gt;").doesNotContain("<b>Rome</b>");

        send(join(), boris);

        assertThat(page("/pockets", boris)).contains("&lt;b&gt;Rome&lt;/b&gt;").doesNotContain("<b>Rome</b>");
    }
}
