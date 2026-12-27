package app.web;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.exchange.service.ExchangeService;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.service.ScheduledTransferService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.ExchangeRequest;
import app.web.dto.ScheduleRequest;
import app.web.dto.TransferRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** The pages for a wallet that Anna has opened for herself and Boris. Clara has nothing to do with it. */
public class SharedWalletPagesTests extends SignedInPages {

    private static final String WALLETS = "/wallets";

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private CardService cardService;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private ExchangeService exchangeService;

    private User anna;

    private User boris;

    private User clara;

    @BeforeEach
    void setUp() {
        clara = register("clara_m");
        boris = register("boris99");
        anna = register("anna2026");
    }

    private static MockHttpServletRequestBuilder opening(String name, String currency, String username) {
        return post(WALLETS + "/shared").param("nickname", name).param("currency", currency)
                .param("username", username);
    }

    private Wallet shared(User user) {
        return reload(user).getWallets().stream().filter(Wallet::isShared).findFirst().orElseThrow();
    }

    private String household(String action) {
        return WALLETS + "/" + shared(anna).getId() + action;
    }

    private void open() throws Exception {
        send(opening("Household", "EUR", "boris99"), anna);
    }

    private void share() throws Exception {
        open();
        send(put(household("/membership")), boris);
        anna = reload(anna);
        boris = reload(boris);
    }

    private void topUp(User user, String amount) {
        walletService.topUp(user, shared(anna).getId(), new BigDecimal(amount));
        forget();
    }

    private Transaction pay(User user, String cardName, Shop shop, String amount) {
        Card card = cardService.create(user, CardRequest.builder()
                .name(cardName).wallet(shared(anna).getId()).colour(CardColour.INDIGO).build());
        Transaction payment = cardService.pay(user, card.getId(), shop, new BigDecimal(amount));
        forget();
        return payment;
    }

    private Transaction send(User user, UUID wallet, String receiver, String amount) {
        Transaction payment = walletService.transfer(user, TransferRequest.builder()
                .walletId(wallet).recipientUsername(receiver).amount(new BigDecimal(amount)).build());
        forget();
        return payment;
    }

    private void move(User user, UUID from, UUID to, String amount) {
        exchangeService.exchange(user, ExchangeRequest.builder().from(from).to(to)
                .amount(new BigDecimal(amount)).quoted(new BigDecimal(amount)).build());
        forget();
    }

    /** The newest first. */
    private List<Transaction> activityOf(User user) {
        return transactionService.getLatestByUserId(user.getId(), 20);
    }

    /** What somebody reads there, on one line. */
    private static String text(String html) {
        // A balance is set in two sizes
        return html.replace("<span class=\"minor\">", "").replaceAll("(?s)<(script|style|svg).*?</\\1>", " ")
                .replaceAll("(?<=\\d)</span>(?=\\.\\d\\d)", "").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
    }

    private static String dialog(String html, String id) {
        String from = html.substring(html.indexOf("id=\"" + id + "\""));
        return from.substring(0, from.indexOf("</dialog>"));
    }

    /* ------------------------------------------------------------- opening */

    @Test
    @DisplayName("Whoever has none can open one, whatever their plan is, and it is explained what that means")
    void whenNoWalletIsShared_thenOneCanBeOpened() throws Exception {
        String html = page(WALLETS, anna);

        assertThat(text(html)).contains("1 wallet open. Your Standard plan includes 1 wallet, and one for two people.",
                "Open a wallet for two");
        assertThat(text(dialog(html, "open-shared"))).contains("Who shares it with you?", "They have to accept.",
                "each of you can use all of its money", "Euro (EUR)", "US Dollar (USD)");
    }

    @Test
    void whenItIsOpened_thenItIsThereAtOnce_andSaysWhoIsInvited() throws Exception {
        String html = sendAndFollow(opening(" Household ", "USD", " boris99 "), anna);

        assertThat(text(html)).contains("Household is open, and boris99 is invited.",
                "boris99 is invited and has not answered yet.", "For two",
                // It does not count
                "1 wallet open. Your Standard plan includes 1 wallet, and one for two people.")
                .doesNotContain("Open a wallet for two", "Make it my main wallet");
        assertThat(html).contains("$0").containsOnlyOnce("badge-iris\">Main");
        assertThat(shared(anna).getNickname()).isEqualTo("Household");
        assertThat(html).doesNotContain("id=\"invite-" + shared(anna).getId());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|EUR|boris99|Give the wallet a name", "'  '|EUR|boris99|Give the wallet a name",
            "A name that is far too long for one|EUR|boris99|Use at most 30 characters",
            "Household||boris99|Choose one from the list", "Household|XXX|boris99|Choose one from the list",
            "Household|nothing|boris99|Choose one from the list",
            "Household|EUR|''|Enter the username of the person you want to share it with",
            "Household|EUR|nobody|Nobody here is called nobody. Check the spelling.",
            "Household|EUR|anna2026|This is your own username."})
    @DisplayName("If something is wrong, the form comes back with what was typed and the reason")
    void whenTheFormIsWrong_thenItSaysWhy(String name, String currency, String username, String reason)
            throws Exception {
        MockHttpServletRequestBuilder form = post(WALLETS + "/shared").param("nickname", name)
                .param("username", username);
        String html = sendAndFollow(currency == null ? form : form.param("currency", currency), anna);

        String dialog = dialog(html, "open-shared");
        assertThat(dialog).contains("aria-invalid=\"true\"", "value=\"" + username + "\"");
        assertThat(html).containsPattern("id=\"open-shared\"[^>]*data-open-now=\"true\"");
        assertThat(text(dialog)).contains(reason);
        assertThat(reload(anna).getWallets()).hasSize(1);
    }

    /* --------------------------------------------------------- invitations */

    @Test
    @DisplayName("Whoever is invited sees who invites them to what, but not what is in it, and can join")
    void whenSomebodyIsInvited_thenTheyCanJoin() throws Exception {
        open();
        topUp(anna, "56.78");

        String html = page(WALLETS, boris);
        assertThat(html).contains("id=\"" + shared(anna).getId() + "\"");
        assertThat(text(html)).contains("Invitations", "Household",
                "anna2026 invites you to share this wallet in Euro (EUR).",
                "Share one only with somebody you trust").doesNotContain("56");

        assertThat(text(sendAndFollow(put(household("/membership")), boris)))
                .contains("You share Household with anna2026 now.", "Shared with anna2026.", "€56.78")
                .doesNotContain("Invitations", "Open a wallet for two");
        assertThat(text(page(WALLETS, anna))).contains("Shared with boris99.").doesNotContain("is invited");
    }

    @Test
    void whenTheInvitationIsDeclined_thenSomebodyElseCanBeInvited() throws Exception {
        open();

        assertThat(text(sendAndFollow(delete(household("/invitation")), boris)))
                .contains("You declined the invitation to Household.").doesNotContain("Invitations");

        String html = page(WALLETS, anna);
        assertThat(text(html)).contains("Only you are in it.", "Invite somebody to Household");
        assertThat(text(sendAndFollow(post(household("/invited")).param("username", "clara_m"), anna)))
                .contains("clara_m is invited to Household.", "clara_m is invited and has not answered yet.");
        assertThat(text(sendAndFollow(delete(household("/invited")), anna)))
                .contains("The invitation to clara_m is withdrawn.", "Only you are in it.");
        assertThat(text(sendAndFollow(put(household("/membership")), clara)))
                .contains("This invitation is no longer open.");
    }

    @Test
    void whenAWrongPersonIsInvited_thenTheDialogSaysWhy() throws Exception {
        open();
        send(delete(household("/invited")), anna);

        String html = sendAndFollow(post(household("/invited")).param("username", "nobody"), anna);

        assertThat(html).containsPattern("id=\"invite-" + shared(anna).getId() + "\"[^>]*data-open-now=\"true\"");
        assertThat(text(html)).contains("Nobody here is called nobody. Check the spelling.");
        assertThat(text(sendAndFollow(post(household("/invited")).param("username", " "), anna)))
                .contains("Enter the username of the person you want to invite");
    }

    @Test
    @DisplayName("Whoever is in one already is told why they cannot join another one")
    void whenSomebodyIsInOneAlready_thenTheyCannotJoin() throws Exception {
        open();
        send(opening("Garden", "EUR", "clara_m"), boris);

        String html = page(WALLETS, boris);

        assertThat(text(html)).contains("You can be in one wallet for two at a time. Close Garden before you join another.")
                .contains("Decline");
        assertThat(html).doesNotContain("aria-label=\"Join Household\"");
        assertThat(text(sendAndFollow(put(household("/membership")), boris)))
                .contains("You already have a wallet for two: Garden. Close it before you join another one.");
    }

    @Test
    @DisplayName("Everything about it answers strangers as if there was no such wallet")
    void whenSomebodyElseTries_thenThereIsNoSuchWallet() throws Exception {
        share();
        List<MockHttpServletRequestBuilder> tries = List.of(
                post(household("/invited")).param("username", "clara_m"), delete(household("/invited")),
                delete(household("/membership")).param("balance", "0.00"),
                post(household("/top-ups")).param("amount", "5"), put(household("/nickname")).param("nickname", "Mine"),
                patch(household("/frozen")).param("frozen", "true"), patch(household("/main")),
                get(household("/statement")));

        for (MockHttpServletRequestBuilder form : tries) {
            assertThat(send(form, clara).getResponse().getStatus()).isEqualTo(404);
        }
        assertThat(text(page(WALLETS, clara))).doesNotContain("Household");
    }

    /* ------------------------------------------------------------- leaving */

    @Test
    @DisplayName("Before somebody leaves they read what stays and what ends, and then the other one has it")
    void whenSomebodyLeaves_thenTheMoneyStays() throws Exception {
        share();
        topUp(boris, "40");

        String dialog = dialog(page(WALLETS, boris), "leave-" + shared(anna).getId());
        assertThat(text(dialog)).contains("Leave Household?", "The €40.00 in it stays with anna2026.",
                "Your cards for it are deleted", "Leave wallet");
        assertThat(dialog).contains("name=\"balance\" value=\"40.00\"");

        assertThat(text(sendAndFollow(delete(household("/membership")).param("balance", "40.00"), boris)))
                .contains("You have left Household.", "Open a wallet for two").doesNotContain("Shared with");
        assertThat(text(page(WALLETS, anna))).contains("€40.00", "Only you are in it.");
    }

    @Test
    void whenTheBalanceHasChangedMeanwhile_thenNobodyLeaves() throws Exception {
        share();
        topUp(anna, "40");

        for (String shown : List.of("0.00", "39.99")) {
            assertThat(text(sendAndFollow(delete(household("/membership")).param("balance", shown), boris)))
                    .contains("The balance of Household has changed. Look at it again before you leave.",
                            "Shared with anna2026.");
        }
        assertThat(text(sendAndFollow(delete(household("/membership")), boris)))
                .contains("The balance of Household has changed.");
    }

    @Test
    @DisplayName("Whoever is alone in it closes it, once it is empty")
    void whenNobodyElseIsInIt_thenItIsClosed() throws Exception {
        open();
        topUp(anna, "5");

        String full = dialog(page(WALLETS, anna), "leave-" + shared(anna).getId());
        assertThat(text(full)).contains("Close Household?",
                "There is still €5.00 in it. Move it to another wallet or send it to somebody first.");
        assertThat(full).doesNotContain("<form").contains("/exchange?from=" + shared(anna).getId());

        move(anna, shared(anna).getId(), walletOf(anna).getId(), "5.00");
        String empty = dialog(page(WALLETS, anna), "leave-" + shared(anna).getId());
        assertThat(text(empty)).contains("Close Household?", "boris99 can no longer join it.", "Close wallet");

        assertThat(text(sendAndFollow(delete(household("/membership")).param("balance", "0.00"), anna)))
                .contains("Household is closed.", "Open a wallet for two");
        assertThat(text(page(WALLETS, boris))).doesNotContain("Household");
    }

    @Test
    void whenItIsFrozen_thenItSaysSo_andCanStillBeLeft() throws Exception {
        share();
        send(patch(household("/frozen")).param("frozen", "true"), boris);

        String html = page(WALLETS, anna);
        assertThat(text(html)).contains("Frozen", "Shared with boris99.", "Unfreeze");
        assertThat(html).contains("id=\"leave-" + shared(anna).getId());
        assertThat(html).doesNotContain("/wallets/" + shared(anna).getId() + "/main");
    }

    /* ---------------------------------------------------- who has done what */

    @Test
    @DisplayName("Each row of the other one's activity says who has done it")
    void whenTheOtherOneHasPaid_thenTheRowSaysSo() throws Exception {
        share();
        topUp(anna, "90");
        pay(boris, "Groceries", Shop.CORNER_MARKET, "12.50");
        send(boris, shared(anna).getId(), "clara_m", "3");
        move(boris, walletOf(boris).getId(), shared(anna).getId(), "2.00");
        move(boris, shared(anna).getId(), walletOf(boris).getId(), "1.00");
        String today = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));

        assertThat(text(page("/home", anna))).containsSubsequence(
                "boris99 Taken out, " + today, "-€1.00", "boris99 Added, " + today, "+€2.00",
                "clara_m Sent by boris99, " + today, "-€3.00",
                "Corner Market Groceries by boris99, " + today, "-€12.50");
        assertThat(text(page("/home", boris))).containsSubsequence(
                "To Vault Zero", "From Vault Zero", "clara_m Sent, " + today, "Corner Market Groceries, " + today)
                .doesNotContain("by boris99");
        assertThat(text(page("/transactions", boris))).contains("Money added Top-up by anna2026");
        assertThat(text(page("/transactions?q=BORIS99", anna))).contains("Corner Market", "clara_m", "4 transactions");
        assertThat(text(page("/transactions?q=anna2026", boris))).contains("Money added", "1 transaction");
    }

    @Test
    @DisplayName("The page of a payment says who made it, and offers only what makes sense for the other one")
    void whenAPaymentOfTheOtherOneIsOpened_thenItSaysWhoMadeIt() throws Exception {
        share();
        topUp(anna, "90");
        send(post("/groups").param("name", "Vienna").param("currency", "EUR"), anna);
        send(post("/groups").param("name", "Flat").param("currency", "EUR"), boris);
        Transaction paid = pay(boris, "Groceries", Shop.CORNER_MARKET, "12.50");
        UUID copy = activityOf(anna).get(0).getId();

        String html = page("/transactions/" + copy, anna);
        assertThat(text(html)).contains("Made by boris99", "Card Groceries ••", "Wallet Household",
                "Balance after €77.50", "At Corner Market")
                .doesNotContain("Split this bill", "See your cards", "Block this shop", "Add to Vienna");
        assertThat(html).contains("change-category");
        assertThat(text(page("/transactions/" + paid.getId(), boris)))
                .contains("Split this bill", "See your cards", "Block this shop", "Add to Flat")
                .doesNotContain("Made by");
        assertThat(send(get("/transactions/" + paid.getId()), anna).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(get("/transactions/" + copy), boris).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void whenTheOtherOneHasSentOrMovedMoney_thenThePageOfThePaymentReadsWell() throws Exception {
        share();
        topUp(anna, "90");
        send(anna, walletOf(anna).getId(), "clara_m", "4");

        send(boris, shared(anna).getId(), "clara_m", "3");
        assertThat(text(page("/transactions/" + activityOf(anna).get(0).getId(), anna)))
                .contains("Sent to clara_m", "Made by boris99").doesNotContain("Send again", "You and clara_m");

        move(boris, walletOf(boris).getId(), shared(anna).getId(), "2.00");
        assertThat(text(page("/transactions/" + activityOf(anna).get(0).getId(), anna)))
                .contains("Added by boris99").doesNotContain("Made by", "Received from");

        move(boris, shared(anna).getId(), walletOf(boris).getId(), "1.00");
        assertThat(text(page("/transactions/" + activityOf(anna).get(0).getId(), anna)))
                .contains("Taken out by boris99").doesNotContain("Made by", "Sent to");
    }

    @Test
    @DisplayName("Money that somebody was asked for says who has asked")
    void whenARequestIsPaidIntoIt_thenItSaysWhoAsked() throws Exception {
        share();
        send(post("/requests").param("username", "clara_m").param("amount", "9").param("note", "Rent")
                .param("wallet", shared(anna).getId().toString()), boris);
        RequestEntry request = requestService.getOpen(clara.getId()).get(0);
        send(post("/requests/" + request.id() + "/payment").param("wallet", walletOf(clara).getId().toString())
                .param("ratesDate", ""), clara);

        assertThat(text(page("/home", anna))).contains("clara_m Received, requested by boris99, ", "“Rent”", "+€9.00");
        assertThat(text(page("/transactions/" + activityOf(anna).get(0).getId(), anna)))
                .contains("Received from clara_m", "Requested by boris99");
        assertThat(text(page("/home", boris))).contains("clara_m Received, ").doesNotContain("requested by");
    }

    @Test
    @DisplayName("For what goes into the shared wallet, that wallet is no choice to pay from")
    void whenTheOtherOneAsksForMoneyIntoIt_thenItCannotBePaidFromThere() throws Exception {
        share();
        topUp(anna, "90");
        send(post("/requests").param("username", "boris99").param("amount", "9")
                .param("wallet", shared(anna).getId().toString()), anna);
        RequestEntry request = requestService.getOpen(boris.getId()).get(0);

        String dialog = dialog(page("/requests", boris), "pay-" + request.id());
        assertThat(dialog).contains("Vault Zero").doesNotContain("Household");

        String html = sendAndFollow(post("/requests/" + request.id() + "/payment")
                .param("wallet", shared(anna).getId().toString()).param("ratesDate", ""), boris);
        assertThat(text(html)).contains("The money goes into Household. Choose another wallet.");
    }

    @Test
    @DisplayName("The statement and the file say who has paid, and begin when somebody has joined")
    void whenTheStatementIsRead_thenItSaysWhoHasPaid() throws Exception {
        open();
        YearMonth lastMonth = YearMonth.now().minusMonths(1);
        Wallet wallet = shared(anna);
        wallet.setCreatedOn(lastMonth.atDay(3).atTime(9, 0));
        wallet.setSharedOn(wallet.getCreatedOn());
        forget();
        topUp(anna, "100");
        send(put(household("/membership")), boris);
        boris = reload(boris);
        pay(boris, "Groceries", Shop.CORNER_MARKET, "12.50");
        send(boris, shared(anna).getId(), "clara_m", "3");

        String ofAnna = text(page(household("/statement"), anna));
        assertThat(ofAnna).containsSubsequence("Shared with boris99", "Opening balance €0.00", "Money in €100.00",
                "Money out €15.50", "Closing balance €84.50", "Money added Top-up",
                "Corner Market Groceries •• ", " by boris99", "clara_m Sent by boris99");
        assertThat(page(household("/statement"), anna)).contains("month=" + lastMonth);

        String ofBoris = page(household("/statement?month=" + lastMonth), boris);
        assertThat(ofBoris).doesNotContain("month=" + lastMonth);
        assertThat(text(ofBoris)).containsSubsequence("Shared with anna2026", "Opening balance €100.00",
                "Money in €0.00", "Money out €15.50", "Closing balance €84.50").doesNotContain("Money added");

        String file = page("/transactions/statement", anna);
        assertThat(file).contains("Transaction ID,Category,By\r\n", ",\"Groceries\",\"boris99\"\r\n",
                ",\"Transfers\",\"boris99\"\r\n", ",\"Top-ups\",\"\"\r\n");
    }

    @Test
    @DisplayName("Somebody who comes back does not see what has moved without them")
    void whenSomebodyComesBack_thenTheirStatementBeginsAgain() throws Exception {
        share();
        topUp(anna, "100");
        send(delete(household("/membership")).param("balance", "100.00"), boris);
        topUp(anna, "50");
        send(post(household("/invited")).param("username", "boris99"), anna);
        send(put(household("/membership")), boris);
        topUp(boris, "7");

        assertThat(text(page(household("/statement"), boris))).containsSubsequence(
                "Opening balance €150.00", "Money in €7.00", "Money out €0.00", "Closing balance €157.00");
    }

    /* ---------------------------------------------------- the other pages */

    @Test
    @DisplayName("Home says how much of the balance is not theirs alone")
    void whenAWalletIsShared_thenHomeSaysHowMuchThatIs() throws Exception {
        assertThat(text(page("/home", anna))).contains("In Vault Zero").doesNotContain("shared");
        open();
        topUp(anna, "30");
        assertThat(text(page("/home", anna))).contains("€50.00", "Across 2 wallets").doesNotContain("shared");
        send(put(household("/membership")), boris);

        assertThat(text(page("/home", anna))).contains("€50.00", "Across 2 wallets . €30.00 of it shared with boris99");
        assertThat(text(page("/home", boris))).contains("€50.00", "Across 2 wallets . €30.00 of it shared with anna2026");
    }

    @Test
    @DisplayName("It can be used wherever a wallet is chosen, after the own ones, but not for pockets or links")
    void whenAWalletIsShared_thenItCanBeChosen() throws Exception {
        share();
        topUp(anna, "30");

        for (User person : List.of(anna, boris)) {
            for (String path : List.of("/transfers", "/cards", "/requests", "/scheduled", "/requests/split",
                    "/exchange", "/subscriptions")) {
                assertThat(page(path, person)).as(path).containsSubsequence("Vault Zero", "Household");
            }
            assertThat(page("/pockets", person)).doesNotContain("Household");
            assertThat(page("/exchange", person)).doesNotContain("It takes two wallets");
        }
    }

    @Test
    void whenTheSharedWalletHasAnotherCurrency_thenALinkDoesNotOfferIt() throws Exception {
        send(opening("New York", "USD", "boris99"), anna);

        assertThat(shared(anna).getCurrency().getCurrencyCode()).isEqualTo("USD");
        assertThat(page("/requests/link", anna)).doesNotContain("USD");
    }

    @Test
    @DisplayName("Whom the other one has paid is nobody to send money to again")
    void whenTheOtherOneHasPaidSomebody_thenTheyAreNotSuggested() throws Exception {
        share();
        topUp(anna, "30");
        send(boris, shared(anna).getId(), "clara_m", "3");

        assertThat(text(page("/home", anna))).doesNotContain("Send again");
        assertThat(page("/transfers", anna)).doesNotContain("value=\"clara_m\"");
        assertThat(text(page("/home", boris))).contains("Send again");
    }

    @Test
    @DisplayName("Before an account is closed it says who keeps the wallet")
    void whenAnAccountIsClosed_thenItSaysWhoKeepsTheWallet() throws Exception {
        share();
        topUp(anna, "30");
        walletService.withdrawal(boris, walletOf(boris).getId(), new BigDecimal("20.00"), "Everything");
        forget();

        assertThat(text(page("/close-account", boris))).contains("This cannot be undone",
                "Household and the €30.00 in it stay with anna2026.");
        sendAndLogOut(boris);
        assertThat(text(page(WALLETS, anna))).contains("Only you are in it.", "€30.00");
    }

    private void sendAndLogOut(User user) throws Exception {
        assertThat(send(post("/close-account").param("password", "123123"), user).getResponse().getRedirectedUrl())
                .startsWith("/login");
    }

    @Test
    void whenSomebodyIsAloneInIt_thenTheMoneyHasToBeMovedBeforeTheyCloseTheirAccount() throws Exception {
        open();
        topUp(anna, "30");

        assertThat(text(page("/close-account", anna))).contains("Before you can leave", "Household Still has €30.00.");
    }

    @Test
    @DisplayName("The names of others are not taken for a part of the page")
    void whenTheNameHasTags_thenTheyAreEscaped() throws Exception {
        send(opening("<b>Home</b>", "EUR", "boris99"), anna);

        assertThat(page(WALLETS, anna)).contains("&lt;b&gt;Home&lt;/b&gt;").doesNotContain("<b>Home");
        assertThat(page(WALLETS, boris)).contains("&lt;b&gt;Home&lt;/b&gt;").doesNotContain("<b>Home");
    }

    @Test
    void whenAmountsAreHidden_thenSoIsWhatTheyShare() throws Exception {
        share();
        topUp(anna, "56.78");

        for (String path : List.of("/home", WALLETS, household("/statement"))) {
            assertThat(mockMvc.perform(get(path).cookie(new Cookie("amounts", "hidden"))
                            .with(user(as(anna, UserRole.USER))))
                    .andReturn().getResponse().getContentAsString()).as(path)
                    .contains("••••", "boris99").doesNotContain("€56", "€76");
        }
    }

    @Test
    @DisplayName("A plan can be paid from it, and the page of the other one names the plan")
    void whenAPlanIsPaidFromIt_thenBothSeeIt() throws Exception {
        share();
        topUp(anna, "100");

        send(post("/subscriptions").param("subscriptionType", "PREMIUM").param("period", "MONTHLY")
                .param("walletId", shared(anna).getId().toString()).param("ratesDate", ""), boris);

        assertThat(reload(boris).getPlan()).isEqualTo(SubscriptionType.PREMIUM);
        assertThat(text(page("/home", anna))).contains("Premium plan Plan payment by boris99");
    }

    @Test
    void whenSomethingIsScheduledFromIt_thenLeavingEndsThat() throws Exception {
        share();
        scheduleService.create(boris, ScheduleRequest.builder().username("clara_m").amount(BigDecimal.ONE)
                .wallet(shared(anna).getId()).frequency(Frequency.MONTHLY)
                .firstDay(LocalDate.now().plusDays(3)).build());
        forget();
        assertThat(text(page("/scheduled", boris))).contains("clara_m");

        send(delete(household("/membership")).param("balance", "0.00"), boris);

        assertThat(text(page("/scheduled", boris))).doesNotContain("clara_m");
    }
}
