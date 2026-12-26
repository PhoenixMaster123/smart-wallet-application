package app.web;

import app.user.model.User;
import app.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What happens to somebody who does something unusual, or at an unusual moment. */
class EdgeCaseTests extends LoginPages {

    private static final String OUTDATED = "That page was open for too long, so nothing was sent. Try again.";

    private User anna;

    private User boris;

    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        anna = register("anna2026");
        boris = register("boris99");
        session = logIn(anna);
    }

    /* ---------------------------------------------------- forms from before */

    @ParameterizedTest
    @CsvSource({
            "/transfers,  /login,    Log in again.",
            "/login,      /login,    Log in again.",
            "/login/code, /login,    Log in again.",
            "/register,   /register, Fill it in again."
    })
    @DisplayName("A form that was open until the session ended can be started again. That is no error page")
    void whenTheSessionIsOver_andAFormIsSent_thenThePageSaysWhatToDo(String form, String next, String advice)
            throws Exception {
        MockHttpSession other = new MockHttpSession();

        mockMvc.perform(post(form).session(other).param("amount", "5")).andExpect(redirectedUrl(next + "?outdated"));

        assertThat(page(next + "?outdated", other))
                .contains("That page was open for too long, or your browser blocks cookies. " + advice);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/transfers", "/requests", "/requests/split", "/scheduled", "/exchange", "/wallets",
            "/cards", "/pockets", "/budgets", "/subscriptions", "/security", "/notifications", "/users/ANNA/profile"})
    @DisplayName("Every page with a form can say that its form was outdated")
    void whenAnyFormIsOutdated_thenItsPageSaysSo(String page) throws Exception {
        String path = page.replace("ANNA", anna.getId().toString());

        mockMvc.perform(post(path).session(session).header("Host", "localhost")
                .header("Referer", "http://localhost" + path)).andExpect(redirectedUrl(path));

        assertThat(page(path, session)).containsOnlyOnce(OUTDATED);
    }

    @Test
    @DisplayName("After a login in another tab, a form in this one opens its page again and says that nothing was sent")
    void whenAFormBelongsToAnEarlierSession_thenItsPageOpensAgain() throws Exception {
        mockMvc.perform(transfer("5").session(session).header("Host", "localhost")
                        .header("Referer", "http://localhost/transfers?wallet=" + walletOf(anna).getId()))
                .andExpect(redirectedUrl("/transfers?wallet=" + walletOf(anna).getId()));

        assertThat(page("/wallets", session)).as("another tab").doesNotContain(OUTDATED);
        assertThat(page("/transfers", session)).contains(OUTDATED);
        assertThat(page("/transfers", session)).as("said once").doesNotContain(OUTDATED);
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"http://elsewhere.example/logout", "http://localhost:81/wallets",
            "http://localhost//elsewhere.example/wallets", "not an address", ""})
    @DisplayName("Only the pages of this application are opened again")
    void whenTheFormComesFromSomewhereElse_thenHomeFollows(String referer) throws Exception {
        MockHttpServletRequestBuilder form = transfer("5").session(session).header("Host", "localhost");
        if (referer != null) {
            form.header("Referer", referer);
        }

        mockMvc.perform(form).andExpect(redirectedUrl("/home"));

        assertThat(page("/home", session)).contains(OUTDATED);
    }

    @Test
    @DisplayName("A second tab with the login page leads home, once somebody has logged in with the first one")
    void whenSomebodyWhoIsLoggedInLogsInAgain_thenHomeFollows() throws Exception {
        mockMvc.perform(post("/login").session(session).param("username", "anna2026").param("password", PASSWORD)
                .header("Host", "localhost").header("Referer", "http://localhost/login"))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/login").session(session)).andExpect(redirectedUrl("/home"));

        assertThat(page("/home", session)).doesNotContain(OUTDATED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/login", "/register"})
    void whenSomebodyIsLoggedIn_thenThereIsNothingToLogInTo(String path) throws Exception {
        mockMvc.perform(get(path).session(session)).andExpect(redirectedUrl("/home"));
    }

    @Test
    @DisplayName("Somebody else's page is still an error, and not an old form")
    void whenAPageIsForOthers_thenItIsForbidden() throws Exception {
        mockMvc.perform(get("/users").session(session)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Dialogs do not open without it, and nobody would know why")
    void whenJavaScriptIsOff_thenEveryPageSaysSo() throws Exception {
        assertThat(page("/wallets", session)).containsSubsequence("</header>", "<noscript>",
                "JavaScript is turned off in your browser. Most buttons here need it.", "</noscript>", "<main");
    }

    /* ------------------------------------------------------------- accounts */

    @Test
    @DisplayName("Phone keyboards like to add a space after a word")
    void whenAUsernameHasASpaceAtItsEnd_thenItIsLeftOut() throws Exception {
        mockMvc.perform(post("/register").with(csrf()).param("username", "carla77 ").param("password", "river-77 ")
                .param("country", "GERMANY")).andExpect(redirectedUrl("/login"));
        forget();

        MockHttpSession carla = new MockHttpSession();
        enterPassword(carla, "carla77", "river-77").andExpect(redirectedUrl("/login?error"));
        enterPassword(carla, "carla77", "river-77 ").andExpect(redirectedUrl("/home"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status", "role"})
    @DisplayName("Administrators cannot lock themselves out, also not with a request that the page has no button for")
    void whenAnAdministratorSwitchesTheirOwnAccount_thenItIsForbidden(String what) throws Exception {
        userService.switchRole(anna.getId());
        forget();
        MockHttpSession admin = logIn(anna);

        submit(patch("/users/{id}/" + what, anna.getId()), admin).andExpect(status().isForbidden());
        submit(patch("/users/{id}/" + what, boris.getId()), admin).andExpect(redirectedUrl("/users"));

        assertThat(reload(anna)).satisfies(account -> {
            assertThat(account.isActive()).isTrue();
            assertThat(account.getRole()).isEqualTo(UserRole.ADMIN);
        });
    }

    @Test
    @DisplayName("Nobody could get at money that is sent to a deactivated account")
    void whenAnAccountIsDeactivated_thenNobodySendsMoneyThere() throws Exception {
        userService.switchStatus(boris.getId());
        forget();

        assertThat(shown(transfer("5"))).contains("boris99 cannot receive money at the moment.");
        assertThat(submitAndFollow(post("/scheduled").param("amount", "5").param("frequency", "ONCE")
                .param("wallet", walletOf(anna).getId().toString()).param("username", "boris99")
                .param("firstDay", LocalDate.now().plusDays(3).toString()), session))
                .contains("Payments with boris99 are not possible at the moment.");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("Somebody who cannot log in cannot pay a request either")
    void whenAnAccountIsDeactivated_thenNobodyAsksItForMoney() throws Exception {
        userService.switchStatus(boris.getId());
        forget();
        String wallet = walletOf(anna).getId().toString();

        assertThat(submitAndFollow(post("/requests").param("amount", "5").param("wallet", wallet)
                .param("username", "boris99"), session))
                .contains("Payments with boris99 are not possible at the moment.");
        assertThat(shown(post("/requests/split").param("amount", "5").param("wallet", wallet)
                .param("people", "boris99"))).contains("Payments with boris99 are not possible at the moment.");
    }

    @ParameterizedTest
    @CsvSource({
            "firstName,      31,  '',                    '',            Use at most 30 characters",
            "lastName,       31,  '',                    '',            Use at most 30 characters",
            "email,          60,  '',                    @LONG,         Use at most 254 characters",
            "profilePicture, 236, https://example.com/,  '',            This link is too long.",
            "profilePicture, 5,   http://example.com/,   '',            Enter a full link that starts with https://",
            "profilePicture, 5,   ftp://example.com/,    '',            Enter a full link that starts with https://"
    })
    @DisplayName("What does not fit into the database is a message at its field and not an error page")
    void whenSomethingInTheProfileDoesNotFit_thenTheFormSaysSo(String field, int length, String before, String after,
                                                               String problem) throws Exception {
        String end = after.replace("@LONG", "@" + ("y".repeat(60) + ".").repeat(4) + "example.com");

        assertThat(shown(profile().param(field, before + "x".repeat(length) + end))).contains(problem);
    }

    @Test
    void whenSomethingInTheProfileJustFits_thenItIsSaved() throws Exception {
        submit(profile().param("firstName", "\u674E").param("lastName", "x".repeat(30))
                .param("email", "x".repeat(60) + "@" + ("y".repeat(60) + ".").repeat(3) + "example.co")
                .param("profilePicture", "https://example.com/" + "x".repeat(235)), session)
                .andExpect(redirectedUrl("/home"));

        assertThat(reload(anna)).satisfies(account -> {
            assertThat(account.getFirstName()).isEqualTo("\u674E");
            assertThat(account.getEmail()).hasSize(254);
            assertThat(account.getProfilePicture()).hasSize(255);
        });
    }

    /* ----------------------------------------------------- dates and names */

    @Test
    @DisplayName("A year like 2206 is a typing mistake")
    void whenADateIsFarAway_thenTheFormSaysSo() throws Exception {
        String wallet = walletOf(anna).getId().toString();
        LocalDate last = LocalDate.now().plusYears(30);

        assertThat(submitAndFollow(pocket(wallet, last), session)).contains("Pocket for 30 years")
                .doesNotContain("Choose a day");
        assertThat(submitAndFollow(pocket(wallet, last.plusDays(1)), session))
                .contains("Choose a day in the next 30 years", "max=\"" + last + "\"");
        assertThat(submitAndFollow(post("/scheduled").param("amount", "5").param("frequency", "ONCE")
                .param("wallet", wallet).param("username", "boris99").param("firstDay", last.plusDays(1).toString()),
                session)).contains("Choose a day in the next 30 years", "max=\"" + last + "\"");
    }

    @Test
    void whenANameIsVeryLong_thenTheMessageRepeatsOnlyItsBeginning() throws Exception {
        String name = "x".repeat(300);

        assertThat(shown(transferTo(name, "5")))
                .contains("Nobody here is called " + "x".repeat(30) + "\u2026. Check the spelling.");
        assertThat(submitAndFollow(post("/requests").param("amount", "5").param("username", name)
                .param("wallet", walletOf(anna).getId().toString()), session))
                .contains("Nobody here is called " + "x".repeat(30) + "\u2026. Check the spelling.");
    }

    private static MockHttpServletRequestBuilder pocket(String wallet, LocalDate targetDate) {
        return post("/pockets").param("name", "Pocket for 30 years").param("wallet", wallet)
                .param("targetAmount", "100").param("targetDate", targetDate.toString());
    }

    private MockHttpServletRequestBuilder profile() {
        return put("/users/{id}/profile", anna.getId());
    }

    private MockHttpServletRequestBuilder transfer(String amount) {
        return transferTo("boris99", amount);
    }

    private MockHttpServletRequestBuilder transferTo(String recipient, String amount) {
        return post("/transfers").param("walletId", walletOf(anna).getId().toString())
                .param("recipientUsername", recipient).param("amount", amount);
    }

    /** The page that shows a form again with what is wrong. */
    private String shown(MockHttpServletRequestBuilder form) throws Exception {
        return submit(form, session).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
