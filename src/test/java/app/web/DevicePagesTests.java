package app.web;

import app.device.model.KnownBrowser;
import app.device.repository.KnownBrowserRepository;
import app.event.NewBrowserUsed;
import app.user.model.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/** Where somebody is logged in, how to change that from another browser, and which browsers are new. */
@RecordApplicationEvents
public class DevicePagesTests extends LoginPages {

    private static final String LAPTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36";
    private static final String PHONE = "Mozilla/5.0 (Android 16; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0";

    @Autowired
    private KnownBrowserRepository browserRepository;

    @Autowired
    private ApplicationEvents events;

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
    }

    /** What a browser has after a login. */
    private record Login(MockHttpSession session, MockHttpServletResponse response) {

        Cookie cookie() {
            return response.getCookie("browser");
        }
    }

    /** @param cookie what the browser has kept since an earlier login, or null */
    private Login logIn(User account, String userAgent, Cookie cookie) throws Exception {
        MockHttpServletRequestBuilder form = post("/login").header("User-Agent", userAgent)
                .param("username", account.getUsername()).param("password", PASSWORD);
        if (cookie != null) {
            form.cookie(cookie);
        }
        MockHttpSession session = new MockHttpSession();
        return new Login(session, submit(form, session).andExpect(redirectedUrl("/home")).andReturn().getResponse());
    }

    private MockHttpSession logIn(User account, String userAgent) throws Exception {
        return logIn(account, userAgent, null).session();
    }

    private static List<String> found(String pattern, String html) {
        return Pattern.compile(pattern).matcher(html).results().map(match -> match.group(1)).toList();
    }

    /** The addresses of the buttons that log out one other browser. */
    private List<String> othersOf(MockHttpSession session) throws Exception {
        return found("action=\"(/security/devices/[^\"]+)\"", page("/security", session));
    }

    private List<String> newsAbout(User account) {
        return events.stream(NewBrowserUsed.class)
                .map(event -> browserRepository.findById(event.browserId()).orElseThrow())
                .filter(browser -> browser.getOwner().getId().equals(account.getId()))
                .map(KnownBrowser::getName).toList();
    }

    /* ------------------------------------------------------ the sessions */

    @Test
    @DisplayName("The page shows every browser that is logged in, and which of them this is")
    void whenSomebodyIsLoggedInTwice_thenBothAreListed() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        MockHttpSession phone = logIn(anna, PHONE);

        String html = page("/security", laptop);

        assertThat(found("<strong[^>]*>([^<]+ on [^<]+)</strong>", html))
                .containsExactly("Chrome on Windows", "Firefox on Android");
        assertThat(html).containsOnlyOnce("This browser").containsOnlyOnce(", last used ")
                .contains("Log out everywhere else");
        assertThat(html.indexOf("This browser")).isLessThan(html.indexOf("Firefox on Android"));
        assertThat(html.indexOf(", last used ")).isGreaterThan(html.indexOf("Firefox on Android"));
        assertThat(found("<strong[^>]*>([^<]+ on [^<]+)</strong>", page("/security", phone)))
                .containsExactly("Firefox on Android", "Chrome on Windows");
    }

    @Test
    void whenThereIsOnlyThisBrowser_thenThereIsNothingToEnd() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        logIn(boris, PHONE);

        assertThat(page("/security", laptop)).contains("Chrome on Windows", "This browser")
                .doesNotContain("Firefox on Android", "Log out everywhere else", "/security/devices");
    }

    @Test
    @DisplayName("One of the others can be logged out, and the rest stays")
    void whenOneIsEnded_thenOnlyThatOneHasToLogInAgain() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        MockHttpSession phone = logIn(anna, PHONE);
        MockHttpSession work = logIn(anna, LAPTOP);
        String address = othersOf(laptop).get(1);
        boolean atWork = othersOf(phone).contains(address);

        String html = submitAndFollow(delete(address), laptop);

        assertThat(html).contains(atWork ? "You are logged out in Chrome on Windows."
                : "You are logged out in Firefox on Android.");
        assertSignedIn(laptop);
        assertSignedIn(atWork ? phone : work);
        assertNotSignedIn(atWork ? work : phone);
        assertThat(othersOf(laptop)).hasSize(1).doesNotContain(address);
    }

    @Test
    void whenAllOthersAreEnded_thenOnlyThisOneStays() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        MockHttpSession phone = logIn(anna, PHONE);
        MockHttpSession work = logIn(anna, LAPTOP);
        MockHttpSession another = logIn(boris, PHONE);

        String html = submitAndFollow(delete("/security/devices"), laptop);

        assertThat(html).contains("You are logged out everywhere but here.")
                .doesNotContain("Firefox on Android", "Log out everywhere else");
        assertSignedIn(laptop);
        assertNotSignedIn(phone);
        assertNotSignedIn(work);
        assertSignedIn(another);
    }

    @Test
    @DisplayName("Nobody sees or ends a login of somebody else, and the answer does not tell that it exists")
    void whenItBelongsToSomebodyElse_thenItIsLeftAlone() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        MockHttpSession work = logIn(boris, LAPTOP);
        MockHttpSession phone = logIn(boris, PHONE);
        String address = othersOf(work).get(0);

        for (String other : List.of(address, "/security/devices/" + UUID.randomUUID())) {
            assertThat(submitAndFollow(delete(other), laptop)).contains("That browser is not logged in any more.");
        }
        assertSignedIn(phone);
        assertSignedIn(work);
    }

    @Test
    @DisplayName("Whoever reads the ID of a session is in it, so no page may show one")
    void whenThePageIsOpened_thenItsAddressesAreRandom() throws Exception {
        MockHttpSession laptop = logIn(anna, LAPTOP);
        MockHttpSession phone = logIn(anna, PHONE);

        assertThat(othersOf(laptop)).singleElement().asString()
                .matches("/security/devices/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                .doesNotEndWith("/" + phone.getId());
    }

    @Test
    void whenTheSecondStepIsOn_thenTheLoginIsListedAfterTheCode() throws Exception {
        turnOnTwoStep(anna);
        MockHttpSession session = new MockHttpSession();
        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        assertThat(browserRepository.count()).isZero();

        submit(post("/login/code").header("User-Agent", PHONE).param("code", code()), session)
                .andExpect(redirectedUrl("/home"));

        assertThat(page("/security", session)).contains("Firefox on Android", "This browser");
        assertThat(browserRepository.count()).isEqualTo(1);
    }

    /* ------------------------------------------------------ new browsers */

    @Test
    @DisplayName("Somebody is told about a browser that they have not used before, but not about their first one")
    void whenTheBrowserIsNew_thenItsOwnerIsTold() throws Exception {
        Cookie laptop = logIn(anna, LAPTOP, null).cookie();
        assertThat(newsAbout(anna)).isEmpty();

        logIn(anna, LAPTOP, laptop);
        assertThat(newsAbout(anna)).isEmpty();

        Cookie phone = logIn(anna, PHONE, null).cookie();
        assertThat(newsAbout(anna)).containsExactly("Firefox on Android");

        logIn(anna, PHONE, phone);
        logIn(anna, LAPTOP, laptop);
        assertThat(newsAbout(anna)).containsExactly("Firefox on Android");
    }

    @Test
    @DisplayName("Two people can share a browser. It is new for each of them once")
    void whenTheBrowserIsKnownToSomebodyElse_thenItIsStillNew() throws Exception {
        logIn(boris, PHONE, null);
        Cookie shared = logIn(anna, LAPTOP, null).cookie();

        Cookie after = logIn(boris, LAPTOP, shared).cookie();
        assertThat(newsAbout(boris)).containsExactly("Chrome on Windows");
        assertThat(after.getValue()).isEqualTo(shared.getValue());

        logIn(boris, LAPTOP, after);
        logIn(anna, LAPTOP, after);
        assertThat(newsAbout(boris)).hasSize(1);
        assertThat(newsAbout(anna)).isEmpty();
    }

    @Test
    @DisplayName("Scripts and other sites do not get the cookie, and it lasts a year")
    void whenSomebodyLogsIn_thenTheBrowserKeepsACookie() throws Exception {
        Login login = logIn(anna, LAPTOP, null);

        assertThat(login.response().getHeaders("Set-Cookie")).filteredOn(header -> header.startsWith("browser="))
                .singleElement().asString()
                .contains("Max-Age=31536000", "Path=/", "HttpOnly", "SameSite=Lax").doesNotContain("Secure");
        assertThat(submit(post("/login").secure(true).param("username", "anna2026").param("password", PASSWORD),
                new MockHttpSession()).andReturn().getResponse().getHeaders("Set-Cookie"))
                .filteredOn(header -> header.startsWith("browser=")).singleElement().asString().contains("Secure");
        assertThat(browserRepository.findAll()).hasSize(2).extracting(KnownBrowser::getToken)
                .allMatch(token -> token.length() == 64 && !token.contains(login.cookie().getValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "not-a-token", "' or 1=1 --"})
    void whenTheCookieIsNoneOfOurs_thenTheBrowserGetsANewOne(String value) throws Exception {
        Login login = logIn(anna, LAPTOP, new Cookie("browser", value));

        assertThat(login.cookie().getValue()).hasSize(36).isNotEqualTo(value);
        assertSignedIn(login.session());
    }

    @Test
    @DisplayName("A browser that is used again and again stays known, however old it is")
    void whenABrowserIsUsedAgain_thenItsYearStartsAgain() throws Exception {
        Cookie laptop = logIn(anna, LAPTOP, null).cookie();
        browserRepository.findAll().forEach(browser -> browser.setLastLogin(LocalDateTime.now().minusDays(364)));
        forget();

        assertThat(logIn(anna, LAPTOP, laptop).cookie().getMaxAge()).isEqualTo(31_536_000);

        assertThat(browserRepository.findAll()).singleElement().satisfies(browser ->
                assertThat(browser.getLastLogin()).isAfter(LocalDateTime.now().minusMinutes(1)));
    }

    @Test
    @DisplayName("Browsers that were not used for a year are forgotten, like the cookie")
    void whenABrowserWasNotUsedForAYear_thenItIsForgotten() throws Exception {
        logIn(anna, PHONE, null);
        logIn(boris, PHONE, null);
        browserRepository.findAll().forEach(browser -> browser.setLastLogin(LocalDateTime.now().minusDays(366)));
        forget();

        logIn(anna, LAPTOP, null);

        assertThat(browserRepository.findAll()).extracting(browser -> browser.getOwner().getUsername(),
                KnownBrowser::getName).containsExactlyInAnyOrder(
                tuple("anna2026", "Chrome on Windows"), tuple("boris99", "Firefox on Android"));
    }
}
