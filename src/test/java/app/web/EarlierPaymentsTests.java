package app.web;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@DisplayName("Earlier payments, beside a payment, beside a form and on the home page")
class EarlierPaymentsTests extends SignedInPages {

    private static final String FIRST = "This is the first one.";

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private ViewFormat format;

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

    private Transaction pay(User sender, User recipient, String amount) {
        return pay(sender, recipient, amount, null);
    }

    private Transaction pay(User sender, User recipient, String amount, String note) {
        return payFrom(walletOf(sender), sender, recipient, amount, note);
    }

    private Transaction payFrom(Wallet wallet, User sender, User recipient, String amount, String note) {
        Transaction payment = walletService.transfer(sender, TransferRequest.builder().walletId(wallet.getId())
                .recipientUsername(recipient.getUsername()).amount(new BigDecimal(amount)).note(note).build());
        forget();
        return payment;
    }

    private Card cardOf(User owner) {
        return cardService.create(owner, CardRequest.builder().name("Everyday").wallet(walletOf(owner).getId())
                .colour(CardColour.IRIS).build());
    }

    private Transaction pay(Card card, Shop shop, String amount) {
        Transaction payment = cardService.pay(anna, card.getId(), shop, new BigDecimal(amount));
        forget();
        return payment;
    }

    private String page(Transaction payment, User owner) throws Exception {
        return page("/transactions/" + payment.getId(), owner);
    }

    /** What a page has under this heading. */
    private static String under(String heading, String html) {
        String start = ">" + heading + "</h2>";
        assertThat(html).contains(start);
        return html.substring(html.indexOf(start), html.indexOf("</section>", html.indexOf(start)));
    }

    private static List<String> rows(String html) {
        return Arrays.stream(html.split("(?=<a class=\"row[ \"])")).skip(1).toList();
    }

    /* ---------------------------------------------------- beside a payment */

    @Test
    @DisplayName("Everything with the same person is added up in both directions, for each of the two")
    void whenATransferIsOpened_thenTheOthersWithThatPersonAreBesideIt() throws Exception {
        pay(anna, boris, "5.00");
        Transaction back = pay(boris, anna, "1.00");
        pay(anna, carla, "3.00");
        Transaction last = pay(anna, boris, "2.50");

        String beside = under("You and boris99", page(last, anna));

        assertThat(beside).containsSubsequence("Sent", "€7.50", "Received", "€1.00")
                .contains("-€5.00", "+€1.00", "/transactions?q=boris99")
                .doesNotContain("-€2.50", "carla77", "-€3.00", "In euros", FIRST);
        assertThat(under("You and anna2026", page(back, boris)))
                .containsSubsequence("Sent", "€1.00", "Received", "€7.50");
    }

    @Test
    @DisplayName("A shop says what was paid there and how often. A declined payment does not count")
    void whenACardPaymentIsOpened_thenTheOthersInThatShopAreBesideIt() throws Exception {
        Card card = cardOf(anna);
        pay(card, Shop.NOODLE_HOUSE, "99.00");
        pay(card, Shop.NOODLE_HOUSE, "4.20");
        pay(card, Shop.CORNER_MARKET, "1.10");
        Transaction lunch = pay(card, Shop.NOODLE_HOUSE, "6.30");

        assertThat(under("At Noodle House", page(lunch, anna)))
                .containsSubsequence("Paid", "€10.50", "Payments", ">2<")
                .contains("-€4.20", "/transactions?q=Noodle%20House")
                .doesNotContain("Corner Market", "-€6.30", "Received");
    }

    @Test
    @DisplayName("Money put aside in a pocket that is named after a shop was not spent there")
    void whenAPocketHasTheNameOfAShop_thenItIsNotCountedThere() throws Exception {
        Pocket pocket = pocketService.create(anna, PocketRequest.builder().name("Noodle House")
                .wallet(walletOf(anna).getId()).build());
        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("9.00"));

        Transaction lunch = pay(cardOf(anna), Shop.NOODLE_HOUSE, "6.30");

        assertThat(under("At Noodle House", page(lunch, anna)))
                .containsSubsequence("Paid", "€6.30", "Payments", ">1<").contains(FIRST).doesNotContain("€9.00");
    }

    @Test
    @DisplayName("The name is in the heading, so a row says when it was and what for")
    void whenTheOthersAreListed_thenEachBeginsWithItsDay() throws Exception {
        String today = "<strong>" + format.date(LocalDate.now()) + "</strong>";
        pay(anna, boris, "5.00", "Museum tickets");
        pay(anna, boris, "99.00", "Rent");
        Card card = cardOf(anna);
        pay(card, Shop.NOODLE_HOUSE, "4.20");

        String withBoris = under("You and boris99", page(pay(anna, boris, "2.50"), anna));
        String lunches = under("At Noodle House", page(pay(card, Shop.NOODLE_HOUSE, "1.30"), anna));

        assertThat(rows(withBoris)).hasSize(2).allSatisfy(row -> assertThat(row).contains(today))
                .anySatisfy(row -> assertThat(row).contains("Sent “Museum tickets”"))
                .anySatisfy(row -> assertThat(row).contains("Not enough funds “Rent”", "Failed"));
        assertThat(rows(lunches)).singleElement().asString().contains(today, card.getLastFour());
    }

    @Test
    void whenThereIsNoOther_thenItIsTheFirstOne() throws Exception {
        pay(anna, carla, "3.00");

        assertThat(under("You and boris99", page(pay(anna, boris, "5.00"), anna)))
                .contains(FIRST, "€5.00").doesNotContain("See all", "class=\"row");
    }

    @Test
    @DisplayName("What failed is listed, because it was tried, but no money has moved")
    void whenAnotherOneFailed_thenItIsListedButNotCounted() throws Exception {
        pay(anna, boris, "99.00");

        assertThat(under("You and boris99", page(pay(anna, boris, "2.00"), anna)))
                .containsSubsequence("Sent", "€2.00", "Received", "€0.00")
                .contains("-€99.00", "Failed").doesNotContain("€101.00");
    }

    @Test
    void whenThereAreMany_thenTheLatestFiveAreShown() throws Exception {
        for (int cents = 11; cents <= 17; cents++) {
            pay(anna, boris, "0." + cents);
        }

        String beside = under("You and boris99", page(pay(anna, boris, "1.00"), anna));

        assertThat(rows(beside)).hasSize(5);
        assertThat(beside).contains("€1.98", "-€0.17", "-€0.13", "See all").doesNotContain("-€0.12", "-€0.11");
    }

    @Test
    @DisplayName("Amounts in several currencies are added up in euros, and the page says so")
    void whenOneWasInAnotherCurrency_thenTheSumIsInEuros() throws Exception {
        User rich = switchTo(SubscriptionType.PREMIUM, anna);
        Wallet dollars = walletService.open(rich, "Dollars", Currency.getInstance("USD"));
        forget();
        walletService.topUp(rich, dollars.getId(), new BigDecimal("50.00"));
        Transaction inDollars = payFrom(dollars, reload(rich), boris, "10.00", null);
        Transaction inEuros = pay(reload(rich), boris, "2.00");

        assertThat(under("You and boris99", page(inEuros, rich)))
                .containsSubsequence("Sent", format.euro(inDollars.getEuros().add(new BigDecimal("2.00"))))
                .contains("-$10.00", "In euros");
    }

    @Test
    @DisplayName("Transfers from older versions only name the person in their description")
    void whenTheOthersAreOlder_thenTheyCountAsWell() throws Exception {
        pay(anna, boris, "5.00");
        pay(anna, carla, "3.00");
        entityManager.createQuery("update Transaction set counterparty = null, category = null").executeUpdate();

        assertThat(under("You and boris99", page(pay(anna, boris, "2.50"), anna)))
                .contains("€7.50", "-€5.00").doesNotContain("-€3.00");
    }

    @Test
    void whenNobodyIsOnTheOtherSide_thenThePaymentStandsAlone() throws Exception {
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("5.00"));
        forget();
        Transaction topUp = transactionService.getLatestByUserId(anna.getId(), 1).get(0);

        assertThat(page(topUp, anna)).contains("Money added").doesNotContain("You and", "Received", FIRST);
    }

    /* ------------------------------------------------------- beside a form */

    @Test
    @DisplayName("Beside a new transfer are the latest ones, so nobody has to wonder what was paid already")
    void whenMoneyIsAboutToBeSent_thenTheLatestTransfersAreBesideTheForm() throws Exception {
        assertThat(page("/transfers", anna)).doesNotContain("Latest transfers");

        pay(anna, boris, "5.00");
        pay(carla, anna, "1.00");
        pay(anna, boris, "99.00");
        pay(cardOf(anna), Shop.CORNER_MARKET, "1.10");

        assertThat(under("Latest transfers", page("/transfers", anna)))
                .contains("-€5.00", "+€1.00", "carla77", "-€99.00", "Failed").doesNotContain("Corner Market");
        assertThat(send(post("/transfers"), anna).getResponse().getContentAsString())
                .as("also when something is missing").contains("Enter an amount", "Latest transfers");
    }

    @Test
    void whenThereWereManyTransfers_thenFiveAreBesideTheForm() throws Exception {
        for (int cents = 11; cents <= 17; cents++) {
            pay(anna, boris, "0." + cents);
        }

        assertThat(rows(under("Latest transfers", page("/transfers", anna)))).hasSize(5);
    }

    @Test
    @DisplayName("Beside a bill to split are the latest card payments, and one tap fills in the form")
    void whenABillIsAboutToBeSplit_thenTheLatestCardPaymentsAreBesideTheForm() throws Exception {
        assertThat(page("/requests/split", anna)).doesNotContain("Split a card payment");

        Card card = cardOf(anna);
        Transaction dinner = pay(card, Shop.NOODLE_HOUSE, "14.20");
        Transaction declined = pay(card, Shop.CINEMA_LUMEN, "99.00");
        pay(anna, boris, "1.00");

        assertThat(under("Split a card payment", page("/requests/split", anna)))
                .contains("Noodle House", "/requests/split?bill=" + dinner.getId())
                .doesNotContain(declined.getId().toString(), "boris99");
        assertThat(page("/requests/split", boris)).doesNotContain("Split a card payment");
    }

    /* ------------------------------------------------------ on the way there */

    @Test
    @DisplayName("A link can say who gets the money. It fills in the form and sends nothing")
    void whenALinkNamesSomebody_thenTheFormIsFilledIn() throws Exception {
        assertThat(page("/transfers?to=boris99", anna))
                .containsPattern("name=\"recipientUsername\"[^>]*value=\"boris99\"");
        assertThat(page("/transfers?to=\"><script>", anna)).doesNotContain("\"><script>");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void whenSomebodyWasPaid_thenHomeLeadsToTheNextTransferToThem() throws Exception {
        assertThat(page("/home", anna)).doesNotContain("Send again");

        pay(anna, boris, "1.00");
        pay(carla, anna, "1.00");

        assertThat(under("Send again", page("/home", anna)))
                .contains("/transfers?to=boris99").doesNotContain("carla77");
    }
}
