package app.web;

import app.subscription.model.SubscriptionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.view.QrCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Currency;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A link of somebody who wants to be paid. It leads others to a transfer that is filled
 * in. Anybody can write one, so it sends nothing by itself, and nothing in it can go wrong.
 */
class PaymentLinkTests extends LoginPages {

    private static final String LINK = "/pay?to=anna2026&asked=12.50&currency=EUR&note=Pizza night";

    private static final Currency USD = Currency.getInstance("USD");

    private final MockHttpSession session = new MockHttpSession();

    @Autowired
    private TransactionService transactionService;

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
    }

    /** What somebody gets to see who opens a link while they are signed in. */
    private String open(String link, User account) throws Exception {
        mockMvc.perform(get(link).with(user(as(account, UserRole.USER)))).andExpect(status().isOk())
                .andExpect(forwardedUrl("/transfers"));

        return page(link.replace("/pay", "/transfers"), account);
    }

    /** The same with a link as the page writes it. */
    private String openAsWritten(String link, User account) throws Exception {
        return mockMvc.perform(get(URI.create(link.replace("/pay", "/transfers")))
                .with(user(as(account, UserRole.USER)))).andReturn().getResponse().getContentAsString();
    }

    private static String find(String pattern, String page) {
        return Pattern.compile(pattern).matcher(page).results().map(match -> HtmlUtils.htmlUnescape(match.group(1)))
                .findFirst().orElse("");
    }

    private static String valueOf(String field, String page) {
        return find("<input(?=[^>]* name=\"" + field + "\")[^>]* value=\"([^\"]*)\"", page);
    }

    private static String linkOn(String page) {
        return find("data-copy=\"([^\"]*)\"", page);
    }

    private static String codeOn(String page) throws Exception {
        String size = find("<svg class=\"qr\"[^>]*viewBox=\"0 0 (\\d+) ", page);
        return QrCodeUTest.read(new QrCode(Integer.parseInt(size), find("<svg class=\"qr\"[^>]*><path d=\"([^\"]+)\"", page)));
    }

    private BigDecimal balanceOf(User account) {
        return walletOf(reload(account)).getBalance();
    }

    /* ------------------------------------------------------------ whoever opens it */

    @Test
    @DisplayName("Opening a link only fills in a transfer. The money stays where it is until somebody sends it")
    void whenSomebodyOpensALink_thenTheTransferIsFilledIn_andNothingIsSent() throws Exception {
        BigDecimal before = balanceOf(boris);

        String page = open(LINK, boris);

        assertThat(page).contains("anna2026 asks for €12.50.").doesNotContain("in the currency of your wallet");
        assertThat(valueOf("recipientUsername", page)).isEqualTo("anna2026");
        assertThat(valueOf("amount", page)).isEqualTo("12.50");
        assertThat(valueOf("note", page)).isEqualTo("Pizza night");
        assertThat(balanceOf(boris)).isEqualByComparingTo(before);
        assertThat(transactionService.getLatestByUserId(boris.getId(), 10)).isEmpty();
    }

    @Test
    void whenTheFilledInTransferIsSent_thenTheMoneyArrives() throws Exception {
        BigDecimal before = balanceOf(anna);
        String page = open(LINK, boris);

        MvcResult sent = send(post("/transfers").param("walletId", walletOf(boris).getId().toString())
                .param("recipientUsername", valueOf("recipientUsername", page)).param("amount", valueOf("amount", page))
                .param("note", valueOf("note", page)).param("to", valueOf("to", page))
                .param("asked", valueOf("asked", page)).param("currency", valueOf("currency", page)), boris);

        assertThat(sent.getResponse().getRedirectedUrl()).startsWith("/transactions/");
        assertThat(balanceOf(anna)).isEqualByComparingTo(before.add(new BigDecimal("12.50")));
    }

    @Test
    void whenALinkHasNoAmount_thenWhoeverPaysChoosesIt() throws Exception {
        String page = open("/pay?to=anna2026", boris);

        assertThat(valueOf("recipientUsername", page)).isEqualTo("anna2026");
        assertThat(valueOf("amount", page)).isEmpty();
        assertThat(page).doesNotContain("asks for", "name=\"asked\"", "data-price=");
    }

    @Test
    @DisplayName("After a mistake the page still says who asked for how much, whatever was typed since")
    void whenTheTransferIsRefused_thenTheLinkIsNotForgotten() throws Exception {
        String page = send(post("/transfers").param("walletId", walletOf(boris).getId().toString())
                .param("recipientUsername", "nobody99").param("amount", "5").param("note", "Pizza")
                .param("to", "anna2026").param("asked", "12.50").param("currency", "EUR"), boris)
                .getResponse().getContentAsString();

        assertThat(page).contains("Nobody here is called nobody99", "anna2026 asks for €12.50.", "data-price=\"12.50\"");
        assertThat(valueOf("to", page)).isEqualTo("anna2026");
        assertThat(valueOf("asked", page)).isEqualTo("12.50");
        assertThat(valueOf("currency", page)).isEqualTo("EUR");
        assertThat(valueOf("amount", page)).isEqualTo("5");
    }

    /* --------------------------------------------------------------- other currencies */

    @Test
    @DisplayName("Somebody without that currency sends what it takes, so that the amount arrives in full")
    void whenTheAmountIsInAnotherCurrency_thenItIsConverted() throws Exception {
        String page = open("/pay?to=anna2026&asked=12.50&currency=USD", boris);

        assertThat(page).contains("anna2026 asks for $12.50.", "in the currency of your wallet");
        assertThat(valueOf("amount", page)).as("12.50 / 1.0695, rounded up").isEqualTo("11.69");
    }

    @Test
    @DisplayName("The wallet with that currency pays, but only if there is enough in it")
    void whenThereAreSeveralWallets_thenTheRightOneIsChosen() throws Exception {
        boris = switchTo(SubscriptionType.PREMIUM, boris);
        Wallet dollars = walletService.open(boris, "New York", USD);
        forget();
        String link = "/pay?to=anna2026&asked=12.50&currency=USD";

        String page = open(link, boris);
        assertThat(valueOf("amount", page)).isEqualTo("11.69");
        assertThat(page).containsPattern("value=\"" + dollars.getId() + "\"[^>]*data-price=\"12.50\"");

        walletService.topUp(boris, dollars.getId(), new BigDecimal("20"));
        forget();
        page = open(link, boris);
        assertThat(valueOf("amount", page)).isEqualTo("12.50");
        assertThat(page).containsPattern("value=\"" + dollars.getId() + "\"[^>]*selected=\"selected\"")
                .containsPattern("value=\"" + walletOf(boris).getId() + "\"[^>]*data-price=\"11.69\"");
    }

    @Test
    @DisplayName("Without enough money anywhere it is the first wallet that is not frozen")
    void whenNoWalletHasEnough_thenAFrozenOneIsNotChosen() throws Exception {
        boris = switchTo(SubscriptionType.PREMIUM, boris);
        Wallet dollars = walletService.open(boris, "New York", USD);
        walletService.setFrozen(boris, walletOf(boris).getId(), true);
        forget();

        assertThat(open("/pay?to=anna2026&asked=12.50&currency=EUR", boris))
                .containsPattern("value=\"" + dollars.getId() + "\"[^>]*selected=\"selected\"");
    }

    /* ------------------------------------------------------------- not logged in yet */

    @Test
    @DisplayName("Whoever is not logged in learns what it is about, but no text that anybody could have written")
    void whenNobodyIsSignedIn_thenTheLinkSaysWhoAsksForHowMuch() throws Exception {
        assertThat(page(LINK, session)).contains("<h1>Pay anna2026</h1>", "€12.50", "href=\"/login\"", "href=\"/register\"")
                .doesNotContain("Pizza night");
        assertThat(page("/pay?to=anna2026", session)).contains("<h1>Pay anna2026</h1>").doesNotContain("€");
        assertThat(page("/pay?to=\"><script>", session)).doesNotContain("\"><script>");
    }

    @Test
    void whenSomebodyLogsInAfterwards_thenTheyAreBackAtTheLink_butOnlyOnce() throws Exception {
        page(LINK, session);
        enterPassword(session, "boris99", "321321").andExpect(redirectedUrl("/login?error"));

        String next = enterPassword(session, "boris99", PASSWORD).andReturn().getResponse().getRedirectedUrl();
        assertThat(next).startsWith("http://localhost/pay?to=anna2026&asked=12.50&currency=EUR&note=Pizza");
        mockMvc.perform(get(URI.create(next)).session(session)).andExpect(forwardedUrl("/transfers"));

        enterPassword(session, "boris99", PASSWORD).andExpect(redirectedUrl("/home"));
    }

    @Test
    void whenTheSecondStepIsOn_thenTheLinkWaitsForItToo() throws Exception {
        turnOnTwoStep(boris);
        page(LINK, session);

        enterPassword(session, "boris99", PASSWORD).andExpect(redirectedUrl("/login/code"));
        assertThat(enterCode(session, code()).andReturn().getResponse().getRedirectedUrl())
                .startsWith("http://localhost/pay?to=anna2026&asked=12.50");
    }

    @Test
    void whenSomebodyRegistersFirst_thenTheyAreBackAtTheLinkAsWell() throws Exception {
        page(LINK, session);

        submit(post("/register").param("username", "carla77").param("password", "quiet river 7")
                .param("country", "GERMANY"), session).andExpect(redirectedUrl("/login"));
        assertThat(enterPassword(session, "carla77", "quiet river 7").andReturn().getResponse().getRedirectedUrl())
                .startsWith("http://localhost/pay?to=anna2026&asked=12.50");
    }

    @ParameterizedTest
    @DisplayName("Nothing but such a link decides where a login leads")
    @ValueSource(strings = {"/login?continue=https://evil.example", "/login?to=//evil.example", "/transactions",
        "/transactions/statement", "/users"})
    void whenSomebodyComesFromElsewhere_thenTheLoginLeadsHome(String before) throws Exception {
        mockMvc.perform(get(before).session(session).header("Referer", "https://evil.example"));

        submit(post("/login").param("username", "boris99").param("password", PASSWORD)
                .param("continue", "https://evil.example").param("spring-security-redirect", "https://evil.example")
                .header("Referer", "https://evil.example"), session).andExpect(redirectedUrl("/home"));
    }

    /* ------------------------------------------------------------------- odd links */

    @ParameterizedTest
    @CsvSource({"abc, EUR", "-5, EUR", "0, EUR", "1.234, EUR", "1234567890123, EUR", "5, XYZ", "5, JPY", "5, ''"})
    void whenTheAmountMakesNoSense_thenItIsLeftOut(String asked, String currency) throws Exception {
        String link = "/pay?to=anna2026&asked=" + asked + "&currency=" + currency;

        assertThat(page(link, session)).contains("Pay anna2026").doesNotContain("asks you for", "outcome-amount");
        String page = open(link, boris);
        assertThat(page).doesNotContain("asks for", "name=\"asked\"");
        assertThat(valueOf("recipientUsername", page)).isEqualTo("anna2026");
        assertThat(valueOf("amount", page)).isEmpty();
    }

    @Test
    void whenTheNoteIsTooLong_orHasSeveralLines_thenItIsLeftOut() throws Exception {
        for (String note : List.of("a".repeat(141), "Pizza%0Anight")) {
            assertThat(valueOf("note", openAsWritten("/pay?to=anna2026&note=" + note, boris))).isEmpty();
        }
    }

    @ParameterizedTest
    @DisplayName("Without a name that somebody can have there is nothing to pay")
    @ValueSource(strings = {"/pay", "/pay?to=", "/pay?to= ", "/pay?to=Support: call 0800 123456"})
    void whenNobodyCanHaveThatName_thenThereIsNoSuchPage(String link) throws Exception {
        mockMvc.perform(get(link).session(session)).andExpect(status().isNotFound());
        mockMvc.perform(get(link).with(user(as(boris, UserRole.USER)))).andExpect(status().isNotFound());
    }

    @Test
    void whenSomebodyOpensTheirOwnLink_thenTheyGetToThePageItIsFrom() throws Exception {
        MvcResult opened = mockMvc.perform(get(LINK).with(user(as(anna, UserRole.USER)))).andReturn();

        assertThat(opened.getFlashMap().get(DialogForms.NOTICE))
                .isEqualTo("This is your own link. Send it to somebody who should pay you.");
        assertThat(openAsWritten(opened.getResponse().getRedirectedUrl().replace("+", "%20"), anna))
                .contains("asked=12.50&amp;currency=EUR&amp;note=Pizza%20night");
        mockMvc.perform(get("/pay?to=ANNA2026").with(user(as(anna, UserRole.USER))))
                .andExpect(redirectedUrl("/requests/link"));
    }

    /* ----------------------------------------------------------- whoever wants to be paid */

    @Test
    void whenSomebodyLooksForTheirLink_thenTheRequestsPageLeadsToIt() throws Exception {
        assertThat(page("/requests", anna)).contains("href=\"/requests/link\"");
        assertThat(linkOn(page("/requests/link", anna))).isEqualTo("http://localhost/pay?to=anna2026");
    }

    @Test
    @DisplayName("The code and the link hold everything that was filled in, whatever signs it has")
    void whenSomebodyMakesALink_thenItHoldsWhatTheyFilledIn() throws Exception {
        String note = "Pizza & Cola = 100% \"gut\" + mehr? \uD83C\uDF55";
        String page = mockMvc.perform(get("/requests/link").param("asked", "12,5").param("currency", "EUR")
                .param("note", note).with(user(as(anna, UserRole.USER)))).andReturn().getResponse().getContentAsString();

        String link = linkOn(page);
        assertThat(link).startsWith("http://localhost/pay?to=anna2026&asked=12.50&currency=EUR&note=Pizza%20%26%20");
        assertThat(codeOn(page)).isEqualTo(link);
        String opened = openAsWritten(link, boris);
        assertThat(opened).contains("anna2026 asks for €12.50.");
        assertThat(valueOf("note", opened)).isEqualTo(note);
    }

    @ParameterizedTest
    @DisplayName("Names of older accounts may have signs that mean something in an address")
    @ValueSource(strings = {"max & moritz", "a+b=100%/x?#;", "\"><b>anna</b>", "Петър Иванов", "{anna}"})
    void whenANameHasUnusualSigns_thenItsLinkStillLeadsToIt(String name) throws Exception {
        String page = page("/requests/link", register(name));

        assertThat(linkOn(page)).matches("http://localhost/pay\\?to=[\\w%.+-]+");
        assertThat(codeOn(page)).isEqualTo(linkOn(page));
        assertThat(valueOf("recipientUsername", openAsWritten(linkOn(page), boris))).isEqualTo(name);
    }

    @Test
    @DisplayName("Messengers leave a dot at the end of a link out, and anna2026 is somebody else than anna2026.")
    void whenANameEndsWithADot_thenItsLinkDoesNot() throws Exception {
        String link = linkOn(page("/requests/link", register("anna2026.")));

        assertThat(link).isEqualTo("http://localhost/pay?to=anna2026%2E");
        assertThat(valueOf("recipientUsername", openAsWritten(link, boris))).isEqualTo("anna2026.");
    }

    @ParameterizedTest
    @DisplayName("A link without the amount that was typed would be worse than none")
    @CsvSource(delimiter = '|', value = {"0 | Enter an amount above zero", "-1 | Enter an amount above zero",
        "1.234 | Enter an amount like 12.50, with at most two decimals", "abc | Enter an amount like 12.50"})
    void whenTheAmountIsWrong_thenThereIsNoLink(String typed, String reason) throws Exception {
        assertThat(page("/requests/link?asked=" + typed + "&currency=EUR", anna)).contains(reason)
                .doesNotContain("class=\"qr\"", "/pay?to=");
    }

    @Test
    void whenThereIsOnlyOneCurrency_thenThereIsNothingToChoose() throws Exception {
        String page = page("/requests/link", anna);
        assertThat(page).doesNotContain("<select");
        assertThat(valueOf("currency", page)).isEqualTo("EUR");

        anna = switchTo(SubscriptionType.PREMIUM, anna);
        walletService.open(anna, "New York", USD);
        forget();
        assertThat(page("/requests/link?currency=USD", anna)).containsPattern("value=\"USD\"[^>]*selected=\"selected\"")
                .contains("US Dollar (USD)", "Euro (EUR)").doesNotContain("(GBP)");
    }
}
