package app.web;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.request.model.PaymentRequestStatus;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.TransferRequest;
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
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Asking other people for money, alone or as shares of a bill. */
public class RequestPagesTests extends SignedInPages {

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private CardService cardService;

    /** All of them have €20.00 in Vault Zero. */
    private User anna;

    private User boris;

    private User carla;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
        carla = register("carla77");
    }

    private static MockHttpServletRequestBuilder ask(String username, String amount, Wallet into) {
        return post("/requests").param("username", username).param("amount", amount)
                .param("wallet", into.getId().toString());
    }

    private static MockHttpServletRequestBuilder split(String amount, String people, boolean sharing, Wallet into) {
        MockHttpServletRequestBuilder form = post("/requests/split").param("amount", amount).param("people", people)
                .param("_sharing", "on").param("wallet", into.getId().toString());
        return sharing ? form.param("sharing", "true") : form;
    }

    private static MockHttpServletRequestBuilder payment(RequestEntry request, Wallet from) {
        return post("/requests/" + request.id() + "/payment").param("wallet", from.getId().toString())
                .param("ratesDate", "2026-12-24");
    }

    private static MockHttpServletRequestBuilder decline(RequestEntry request) {
        return patch("/requests/" + request.id() + "/declined");
    }

    private static MockHttpServletRequestBuilder cancel(RequestEntry request) {
        return patch("/requests/" + request.id() + "/cancelled");
    }

    /** The only request that waits for an answer. */
    private RequestEntry open(User user) {
        forget();
        List<RequestEntry> open = requestService.getOpen(user.getId());
        assertThat(open).hasSize(1);
        return open.get(0);
    }

    private RequestEntry annaAsksBoris(String amount) throws Exception {
        send(ask("boris99", amount, walletOf(anna)).param("note", "Pizza night"), anna);
        return open(boris);
    }

    private void assertBalances(String ofAnna, String ofBoris) {
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo(ofAnna);
        assertThat(walletOf(reload(boris)).getBalance()).isEqualByComparingTo(ofBoris);
    }

    private PaymentRequestStatus statusFor(User user) {
        forget();
        return requestService.getAnswered(user.getId()).get(0).status();
    }

    /* ---------------------------------------------------------------- asking */

    @Test
    void whenThereAreNoRequests_thenThePageSaysWhatTheyAreFor() throws Exception {
        assertThat(page("/requests", anna)).contains("No requests yet", "data-open=\"new-request\"",
                "href=\"/requests/split\"").doesNotContain("Waiting for you", "Waiting for others", "Earlier");
    }

    @Test
    @DisplayName("A request shows up for both, and moves no money")
    void whenMoneyIsRequested_thenBothSeeIt() throws Exception {
        String html = sendAndFollow(ask(" boris99 ", "12.50", walletOf(anna)).param("note", " Pizza night "), anna);

        RequestEntry request = open(boris);
        assertThat(html).contains("You requested €12.50 from boris99.", "Waiting for others", "“Pizza night”",
                "/requests/" + request.id() + "/cancelled").doesNotContain("Waiting for you", "/payment");
        assertThat(page("/requests", boris)).contains("Waiting for you", "anna2026", "€12.50", "“Pizza night”",
                "id=\"pay-" + request.id() + "\"", "/requests/" + request.id() + "/declined")
                .doesNotContain("Waiting for others", "/cancelled");
        assertThat(page("/requests", carla)).contains("No requests yet");
        assertBalances("20.00", "20.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "nobody|12.50|Dinner|Nobody here is called nobody. Check the spelling.",
            "anna2026|12.50|Dinner|This is your own username.",
            "'  '|12.50|Dinner|Enter the username of the person you are asking",
            "boris99|0|Dinner|Enter an amount above zero",
            "boris99|-5|Dinner|Enter an amount above zero",
            "boris99|0.005|Dinner|two decimals",
            "boris99|1e5|Dinner|Enter an amount like 12.50",
            "boris99|''|Dinner|Enter an amount",
            "boris99|12.50|'Dinner\nand more'|Write the note on one line"
    })
    void whenSomethingMakesNoSense_thenTheDialogOpensAgainAndSaysWhat(String username, String amount, String note,
                                                                      String reason) throws Exception {
        String html = sendAndFollow(ask(username, amount, walletOf(anna)).param("note", note), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(requestService.getOpen(anna.getId())).isEmpty();
    }

    @Test
    void whenTheNoteIsTooLong_thenTheDialogSaysSo() throws Exception {
        assertThat(sendAndFollow(ask("boris99", "5", walletOf(anna)).param("note", "x".repeat(141)), anna))
                .contains("Use at most 140 characters", "data-open-now=\"true\"");
    }

    @Test
    @DisplayName("The money can only go to an active wallet of one's own")
    void whenTheWalletCannotBeUsed_thenNothingIsRequested() throws Exception {
        assertThat(sendAndFollow(post("/requests").param("username", "boris99").param("amount", "5"), anna))
                .contains("Choose a wallet");
        assertThat(send(ask("boris99", "5", walletOf(carla)), anna).getResponse().getStatus()).isEqualTo(404);

        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        assertThat(sendAndFollow(ask("boris99", "5", walletOf(anna)), anna))
                .contains("Vault Zero is frozen. Unfreeze it first.");
        assertThat(requestService.getOpen(anna.getId())).isEmpty();
    }

    @Test
    void whenANoteHasMarkup_thenItIsShownAsItIs() throws Exception {
        send(ask("boris99", "5", walletOf(anna)).param("note", "<b>Mine</b>"), anna);

        assertThat(page("/requests", boris)).contains("&lt;b&gt;Mine&lt;/b&gt;").doesNotContain("<b>Mine</b>");
    }

    /* ------------------------------------------------------------- answering */

    @Test
    @DisplayName("A paid request moves exactly what was asked for, and cannot be paid again")
    void whenARequestIsPaid_thenTheMoneyArrivesOnce() throws Exception {
        RequestEntry request = annaAsksBoris("12.50");

        String html = sendAndFollow(payment(request, walletOf(boris)), boris);

        assertThat(html).contains("Sent to anna2026", "-€12.50", "Pizza night");
        assertBalances("32.50", "7.50");
        assertThat(page("/requests", boris)).contains("Earlier", "You paid").doesNotContain("Waiting for you");
        assertThat(page("/requests", anna)).contains("Earlier", "Paid", "boris99").doesNotContain("Waiting for");

        Transaction arrived = transactionService.getLatestByUserId(anna.getId(), 1).get(0);
        assertThat(arrived.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
        assertThat(arrived.getCounterparty()).isEqualTo("boris99");
        assertThat(arrived.getNote()).isEqualTo("Pizza night");

        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("This request has already been paid.", "notice-loss");
        assertThat(sendAndFollow(decline(request), boris)).contains("This request has already been paid.");
        assertThat(sendAndFollow(cancel(request), anna)).contains("This request has already been paid.");
        assertBalances("32.50", "7.50");
    }

    @Test
    void whenARequestIsDeclined_thenItCannotBePaidAnymore() throws Exception {
        RequestEntry request = annaAsksBoris("12.50");

        assertThat(sendAndFollow(decline(request), boris)).contains("You declined the request from anna2026.",
                "You declined").doesNotContain("Waiting for you");
        assertThat(page("/requests", anna)).contains("Declined").doesNotContain("Waiting for others");
        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("This request has already been declined.");
        assertThat(statusFor(anna)).isEqualTo(PaymentRequestStatus.DECLINED);
        assertBalances("20.00", "20.00");
    }

    @Test
    void whenARequestIsCancelled_thenItCannotBePaidAnymore() throws Exception {
        RequestEntry request = annaAsksBoris("12.50");

        assertThat(sendAndFollow(cancel(request), anna)).contains("Your request to boris99 is cancelled.",
                "You cancelled").doesNotContain("Waiting for others");
        assertThat(page("/requests", boris)).contains("Taken back").doesNotContain("Waiting for you");
        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("This request has already been cancelled.");
        assertThat(statusFor(boris)).isEqualTo(PaymentRequestStatus.CANCELLED);
        assertBalances("20.00", "20.00");
    }

    @Test
    @DisplayName("Neither of them can be taken back, so there is no button that does it at once")
    void whenARequestIsOpen_thenDecliningAndCancellingAskFirst() throws Exception {
        RequestEntry request = annaAsksBoris("12.50");
        String decline = "/requests/" + request.id() + "/declined";
        String cancel = "/requests/" + request.id() + "/cancelled";

        String forBoris = page("/requests", boris);
        assertThat(forBoris).containsOnlyOnce(decline).contains("data-open=\"decline-" + request.id() + "\"");
        assertThat(dialog("decline-" + request.id(), forBoris))
                .contains("Decline the request from anna2026?", "€12.50", "“Pizza night”", decline);

        String forAnna = page("/requests", anna);
        assertThat(forAnna).containsOnlyOnce(cancel).contains("data-open=\"cancel-" + request.id() + "\"");
        assertThat(dialog("cancel-" + request.id(), forAnna))
                .contains("Cancel your request to boris99?", "€12.50", cancel);
    }

    private static String dialog(String id, String html) {
        int start = html.indexOf("id=\"" + id + "\"");
        assertThat(start).as("the dialog " + id).isPositive();
        return html.substring(start, html.indexOf("</dialog>", start));
    }

    @Test
    @DisplayName("Only the person asked can pay or decline, and only the one who asked can cancel")
    void whenSomebodyElseAnswers_thenTheRequestDoesNotExistForThem() throws Exception {
        RequestEntry request = annaAsksBoris("5");

        for (User other : List.of(anna, carla)) {
            assertThat(send(payment(request, walletOf(other)), other).getResponse().getStatus()).isEqualTo(404);
            assertThat(send(decline(request), other).getResponse().getStatus()).isEqualTo(404);
        }
        for (User other : List.of(boris, carla)) {
            assertThat(send(cancel(request), other).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(open(boris).status()).isEqualTo(PaymentRequestStatus.OPEN);
        assertBalances("20.00", "20.00");
    }

    @Test
    @DisplayName("A payment that is not possible leaves the request open and no failed entry behind")
    void whenThereIsNotEnough_thenTheDialogOpensAgain() throws Exception {
        RequestEntry request = annaAsksBoris("20.01");

        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("There is not that much in Vault Zero", "data-open-now=\"true\"");
        assertThat(sendAndFollow(post("/requests/" + request.id() + "/payment"), boris)).contains("Choose a wallet");
        assertThat(send(payment(request, walletOf(carla)), boris).getResponse().getStatus()).isEqualTo(404);

        assertThat(open(boris).id()).isEqualTo(request.id());
        assertThat(transactionService.getLatestByUserId(boris.getId(), 10)).isEmpty();
    }

    @Test
    @DisplayName("The money would lie in an account that nobody can open")
    void whenTheOneWhoAskedIsDeactivated_thenTheRequestWaits() throws Exception {
        RequestEntry request = annaAsksBoris("5");
        userService.switchStatus(anna.getId());
        forget();

        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("anna2026 cannot receive money at the moment.");

        assertThat(open(boris).id()).isEqualTo(request.id());
        assertBalances("20.00", "20.00");
    }

    @Test
    void whenAWalletIsFrozen_thenTheRequestWaits() throws Exception {
        RequestEntry request = annaAsksBoris("5");

        walletService.setFrozen(boris, walletOf(boris).getId(), true);
        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("Vault Zero is frozen. Unfreeze it first.");
        walletService.setFrozen(boris, walletOf(boris).getId(), false);

        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        assertThat(sendAndFollow(payment(request, walletOf(boris)), boris))
                .contains("anna2026 cannot receive money at the moment.");

        assertThat(open(boris).id()).isEqualTo(request.id());
        assertBalances("20.00", "20.00");
    }

    @Test
    @DisplayName("From a wallet in another currency it costs what it takes to arrive in full")
    void whenThePayerHasDollars_thenTheEurosStillArriveInFull() throws Exception {
        Wallet dollars = openDollars("50.00");
        RequestEntry request = annaAsksBoris("10");
        assertThat(page("/requests", boris)).contains("Dollars, $50.00, you pay $10.70");

        String html = sendAndFollow(payment(request, dollars), boris);

        // 10 times 1.0695 is 10.695
        assertThat(html).contains("-$10.70", "anna2026 got", "€10.00");
        assertBalances("30.00", "20.00");
        assertThat(boris.getWallets().get(1).getBalance()).isEqualByComparingTo("50.00");
        assertThat(reload(boris).getWallets().get(1).getBalance()).isEqualByComparingTo("39.30");
    }

    @Test
    @DisplayName("The wallet with the right currency is suggested, or the one that has enough")
    void whenThereAreSeveralWallets_thenTheBestOneIsChosen() throws Exception {
        Wallet dollars = openDollars("50.00");

        RequestEntry small = annaAsksBoris("15");
        assertSuggested(walletOf(boris), dollars);
        send(cancel(small), anna);

        annaAsksBoris("30");
        assertSuggested(dollars, walletOf(boris));
    }

    @Test
    @DisplayName("Dollars are paid with dollars, although the wallet with euros comes first")
    void whenDollarsAreAskedFor_thenTheWalletWithDollarsIsChosen() throws Exception {
        Wallet dollars = openDollars("50.00");
        anna = openDollars(anna, "1.00");

        send(ask("boris99", "5", anna.getWallets().get(1)), anna);

        assertSuggested(dollars, walletOf(boris));
    }

    @Test
    void whenTheBestWalletIsFrozen_thenAnotherOneIsChosen() throws Exception {
        Wallet dollars = openDollars("50.00");
        walletService.setFrozen(boris, walletOf(boris).getId(), true);

        annaAsksBoris("5");

        assertSuggested(dollars, walletOf(boris));
    }

    /** What the dialog of boris has chosen, and what it has not. */
    private void assertSuggested(Wallet suggested, Wallet other) throws Exception {
        assertThat(page("/requests", boris))
                .contains("value=\"" + suggested.getId() + "\" selected=\"selected\"")
                .doesNotContain("value=\"" + other.getId() + "\" selected=\"selected\"");
    }

    /** Puts boris on the Premium plan. Vault Zero has €20.00 again after that. */
    private Wallet openDollars(String balance) {
        boris = openDollars(boris, balance);
        return boris.getWallets().get(1);
    }

    private User openDollars(User user, String balance) {
        User premium = switchTo(SubscriptionType.PREMIUM, user);
        Wallet dollars = walletService.open(premium, "Dollars", Currency.getInstance("USD"));
        walletService.topUp(premium, dollars.getId(), new BigDecimal(balance));
        return reload(premium);
    }

    @Test
    void whenThereWereManyRequests_thenOnlyTheLatestAreListed() throws Exception {
        for (int i = 1; i <= 21; i++) {
            send(ask("boris99", i + ".00", walletOf(anna)), anna);
            send(cancel(open(anna)), anna);
        }

        assertThat(Pattern.compile("You cancelled").matcher(page("/requests", anna)).results().count()).isEqualTo(20);
        assertThat(page("/requests", anna)).contains("€21.00").doesNotContain("€1.00");
    }

    @Test
    @DisplayName("Whoever sent or got money lately can be chosen with one tap")
    void whenMoneyWentEitherWay_thenThosePeopleAreSuggested() throws Exception {
        send(payment(annaAsksBoris("5"), walletOf(boris)), boris);
        send(ask("anna2026", "3", walletOf(carla)), carla);
        assertThat(suggestedTo(anna)).containsExactly("boris99");

        // One payment that fails, then one that arrives
        walletService.transfer(anna, TransferRequest.builder().walletId(walletOf(anna).getId())
                .recipientUsername("carla77").amount(new BigDecimal("900")).build());
        forget();
        assertThat(suggestedTo(anna)).containsExactly("boris99");
        send(payment(open(anna), walletOf(anna)), anna);
        assertThat(suggestedTo(anna)).containsExactly("carla77", "boris99");
    }

    private List<String> suggestedTo(User user) throws Exception {
        forget();
        List<String> forAll = valuesOf("data-fill=\"new-request-username\"", page("/requests", user));
        assertThat(valuesOf("data-add=\"people\"", page("/requests/split", user))).isEqualTo(forAll);
        return forAll;
    }

    private static List<String> valuesOf(String button, String html) {
        return Pattern.compile(button + " value=\"([^\"]*)\"").matcher(html).results()
                .map((MatchResult found) -> found.group(1)).toList();
    }

    /* ------------------------------------------------------ elsewhere */

    @Test
    void whenSomebodyWaitsForMoney_thenHomeSaysSo() throws Exception {
        assertThat(page("/home", boris)).contains("href=\"/requests?open=new-request\"").doesNotContain("asks for");

        annaAsksBoris("12.50");
        assertThat(page("/home", boris)).contains("anna2026 asks for €12.50", "Pizza night", "href=\"/requests\"");
        assertThat(page("/home", anna)).doesNotContain("asks for", "waiting for you");

        send(ask("boris99", "3", walletOf(carla)), carla);
        assertThat(page("/home", boris)).contains("2 requests are waiting for you").doesNotContain("asks for");
    }

    @Test
    void whenRequestsWait_thenTheTabCountsThem() throws Exception {
        assertThat(page("/transfers", boris)).contains("<a href=\"/requests\">Requests</a>");

        annaAsksBoris("12.50");

        for (String path : List.of("/transfers", "/requests", "/requests/split")) {
            assertThat(page(path, boris)).as(path).containsPattern("Requests <span class=\"count\">1</span>");
            assertThat(page(path, anna)).as(path).doesNotContain("class=\"count\"");
        }
    }

    /* ------------------------------------------------------- splitting a bill */

    @Test
    @DisplayName("A bill of €10.00 between three: two requests of €3.33, and €3.34 are one's own")
    void whenABillIsSplit_thenEverybodyIsAskedForTheirShare() throws Exception {
        String html = sendAndFollow(split("10", "boris99, carla77", true, walletOf(anna)).param("note", "Dinner"), anna);

        assertThat(html).contains("You requested €6.66 from 2 people.", "Waiting for others");
        assertThat(requestService.getOpen(anna.getId())).extracting(RequestEntry::person)
                .containsExactlyInAnyOrder("boris99", "carla77");
        for (User friend : List.of(boris, carla)) {
            RequestEntry request = open(friend);
            assertThat(request.amount()).isEqualByComparingTo("3.33");
            assertThat(request.note()).isEqualTo("Dinner");
        }
    }

    @Test
    void whenTheOneWhoAsksPaysNothing_thenTheOthersPayAllOfIt() throws Exception {
        assertThat(sendAndFollow(split("10.01", "boris99 carla77", false, walletOf(anna)), anna))
                .contains("You requested €10.01 from 2 people.");
        assertThat(open(boris).amount()).isEqualByComparingTo("5.01");
        assertThat(open(carla).amount()).isEqualByComparingTo("5.00");
    }

    @Test
    void whenThereIsOnlyOneOtherPerson_thenTheyAreCalledByName() throws Exception {
        assertThat(sendAndFollow(split("9", "boris99", true, walletOf(anna)), anna))
                .contains("You requested €4.50 from boris99.");
    }

    /** What the form shows while it is filled in. */
    private String preview(String amount, String people, boolean sharing) throws Exception {
        MockHttpServletRequestBuilder form = get("/requests/split").param("amount", amount).param("people", people)
                .param("_sharing", "on").param("wallet", walletOf(anna).getId().toString());
        return send(sharing ? form.param("sharing", "true") : form, anna).getResponse().getContentAsString();
    }

    @Test
    @DisplayName("The shares are on the page before anything is sent")
    void whenTheFormIsFilledIn_thenItShowsTheShares() throws Exception {
        String html = preview("10", "boris99,carla77", true);
        assertThat(html).contains("id=\"shares\"", "€3.34", "€3.33", "Request €6.66").doesNotContain("class=\"error\"");

        html = preview("10", "boris99", false);
        assertThat(html).contains("€10.00", "Request €10.00").doesNotContain(">You<");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"''|boris99", "10,|''", "1e|boris99", "-|boris99", "10|' , '",
            "0|boris99", "-5|boris99", "10.005|boris99"})
    @DisplayName("What is not finished yet is no mistake")
    void whenTheFormIsOnlyHalfFilledIn_thenThereAreNoSharesYet(String amount, String people) throws Exception {
        String html = preview(amount, people, true);

        assertThat(html).contains("Enter the total and who pays a share").doesNotContain("class=\"error\"", "Request €");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "10|nobody, boris99|Nobody here is called nobody. Check the spelling.",
            "10|anna2026, boris99|Leave out your own username.",
            "10|' '|Enter who pays a share",
            "10|','|Enter who pays a share",
            "0|boris99|Enter an amount above zero",
            "10.005|boris99|two decimals",
            "''|boris99|Enter an amount",
            "0.02|boris99, carla77|This is too little to split it between 3 people"
    })
    void whenABillCannotBeSplit_thenTheFormSaysWhy(String amount, String people, String reason) throws Exception {
        String html = send(split(amount, people, true, walletOf(anna)), anna).getResponse().getContentAsString();

        assertThat(html).contains(reason, "class=\"error\"");
        assertThat(requestService.getOpen(anna.getId())).isEmpty();
    }

    @Test
    void whenTooManyPeopleShareABill_thenNobodyIsAsked() throws Exception {
        String people = IntStream.rangeClosed(1, 21).mapToObj(i -> "friend" + i).collect(Collectors.joining(","));

        assertThat(send(split("100", people, true, walletOf(anna)), anna).getResponse().getContentAsString())
                .contains("Split it between at most 20 people");
        assertThat(send(split("100", people.replace(",friend21", ""), true, walletOf(anna)), anna).getResponse()
                .getContentAsString()).contains("Nobody here is called friend1.").doesNotContain("at most 20 people");
    }

    @Test
    @DisplayName("One person in two spellings is not asked twice, whether the database tells them apart or not")
    void whenANameIsTypedInTwoWays_thenNobodyIsAskedTwice() throws Exception {
        assertThat(send(split("10", "boris99, BORIS99", true, walletOf(anna)), anna).getResponse()
                .getContentAsString()).contains("class=\"error\"");
        assertThat(requestService.getOpen(boris.getId())).isEmpty();
    }

    @Test
    @DisplayName("A name that is there twice counts once")
    void whenSomebodyIsNamedTwice_thenTheyAreAskedOnce() throws Exception {
        send(split("10", "boris99,boris99", true, walletOf(anna)), anna);

        assertThat(open(boris).amount()).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("One share that cannot be asked for stops all of them")
    void whenOneNameIsWrong_thenNobodyIsAsked() throws Exception {
        send(split("10", "boris99, nobody", true, walletOf(anna)), anna);

        assertThat(requestService.getOpen(boris.getId())).isEmpty();
    }

    @Test
    @DisplayName("What was paid with a card can be split right away")
    void whenABillWasPaidByCard_thenTheFormKnowsIt() throws Exception {
        Card card = cardService.create(anna, CardRequest.builder().name("Everyday").wallet(walletOf(anna).getId())
                .colour(CardColour.IRIS).build());
        Transaction dinner = cardService.pay(anna, card.getId(), Shop.NOODLE_HOUSE, new BigDecimal("14.20"));
        forget();

        assertThat(page("/transactions/" + dinner.getId(), anna)).contains("/requests/split?bill=" + dinner.getId());
        assertThat(page("/requests/split?bill=" + dinner.getId(), anna))
                .contains("value=\"14.20\"", "value=\"Noodle House\"");
        assertThat(send(get("/requests/split").param("bill", dinner.getId().toString()), boris)
                .getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("What was paid from a dollar wallet is split in dollars, and goes back there")
    void whenABillWasPaidInDollars_thenItIsSplitInDollars() throws Exception {
        anna = openDollars(anna, "50.00");
        Wallet dollars = anna.getWallets().get(1);
        Card card = cardService.create(anna, CardRequest.builder().name("New York").wallet(dollars.getId())
                .colour(CardColour.IRIS).build());
        Transaction dinner = cardService.pay(anna, card.getId(), Shop.NOODLE_HOUSE, new BigDecimal("30.00"));
        forget();

        assertThat(page("/requests/split?bill=" + dinner.getId(), anna))
                .containsPattern("value=\"" + dollars.getId() + "\"[^>]* selected=\"selected\"");
        assertThat(send(get("/requests/split").param("amount", "30").param("people", "boris99")
                .param("wallet", dollars.getId().toString()), anna).getResponse().getContentAsString())
                .contains("Request $15.00");

        assertThat(sendAndFollow(split("30", "boris99", true, dollars), anna))
                .contains("You requested $15.00 from boris99.");
        assertThat(open(boris).currency()).isEqualTo(Currency.getInstance("USD"));
    }

    @Test
    void whenACardPaymentFailed_orItWasATransfer_thenThereIsNothingToSplit() throws Exception {
        Card card = cardService.create(anna, CardRequest.builder().name("Everyday").wallet(walletOf(anna).getId())
                .colour(CardColour.IRIS).build());
        Transaction failed = cardService.pay(anna, card.getId(), Shop.NOODLE_HOUSE, new BigDecimal("99.00"));
        RequestEntry request = annaAsksBoris("5");
        send(payment(request, walletOf(boris)), boris);
        Transaction received = transactionService.getLatestByUserId(anna.getId(), 1).get(0);

        assertThat(page("/transactions/" + failed.getId(), anna)).doesNotContain("/requests/split");
        assertThat(page("/transactions/" + received.getId(), anna)).doesNotContain("/requests/split");
    }
}
