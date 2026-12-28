package app.web;

import app.subscription.model.SubscriptionType;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.dto.EditProfileRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Renders the real templates against a real database, once per kind of visitor. */
public class PagesTests extends SignedInPages {

    /** Anything the browser would fetch from another site while showing a page. */
    private static final Pattern EXTERNAL =
            Pattern.compile("(?:src|href)=\"(https?://[^\"]+)\"|url\\((https?://[^)]+)\\)");

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
        walletService.transfer(anna, TransferRequest.builder()
                .walletId(anna.getWallets().get(0).getId())
                .recipientUsername(boris.getUsername())
                .amount(new BigDecimal("7.50"))
                .build());
        forget();
    }

    private String page(String path, UserRole role) throws Exception {
        return page(path, anna, role);
    }

    private static int count(String html, String needle) {
        Matcher matcher = Pattern.compile(Pattern.quote(needle)).matcher(html);
        int found = 0;
        while (matcher.find()) {
            found++;
        }
        return found;
    }

    @ParameterizedTest
    @ValueSource(strings = {"/home", "/wallets", "/pockets", "/cards", "/transfers", "/requests", "/requests/split", "/exchange", "/transactions", "/analytics", "/analytics?period=all", "/budgets", "/scheduled",
            "/subscriptions", "/subscriptions?period=YEARLY", "/subscriptions/history", "/notifications"})
    @DisplayName("Every page renders in the shared frame, without admin links and without other sites")
    void whenAUserOpensAPage_thenItRendersInTheFrame(String path) throws Exception {
        String html = page(path, UserRole.USER);

        assertThat(count(html, "<h1")).isEqualTo(1);
        assertThat(count(html, "<main")).isEqualTo(1);
        assertThat(count(html.replaceAll("(?s)<main.*</main>", ""), "aria-current=\"page\""))
                .as("marked links in the navigation").isBetween(0, 2);
        assertThat(html).contains("anna2026", "class=\"skip\"").doesNotContain("href=\"/users\"", "href=\"/reports\"");
        assertThat(EXTERNAL.matcher(html).results().map(found -> found.group()).toList()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/users", "/reports"})
    void whenAnAdminOpensAnAdminPage_thenItRenders_andAUserIsRefused(String path) throws Exception {
        assertThat(page(path, UserRole.ADMIN)).contains("href=\"/users\"", "href=\"/reports\"");

        mockMvc.perform(get(path).with(user(as(anna, UserRole.USER)))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("The same two buttons follow every user, so they say whom they are about")
    void whenAnAdminOpensTheUsers_thenEveryButtonNamesThePerson() throws Exception {
        assertThat(page("/users", UserRole.ADMIN)).contains("aria-label=\"Make admin: boris99\"",
                "aria-label=\"Deactivate boris99\"");

        userService.switchRole(boris.getId());
        userService.switchStatus(boris.getId());
        forget();

        assertThat(page("/users", UserRole.ADMIN)).contains("aria-label=\"Remove admin: boris99\"",
                "aria-label=\"Activate boris99\"");
    }

    @ParameterizedTest
    @CsvSource({"/, hero", "/login, hero", "/register, hero", "/home, canvas", "/transactions, canvas"})
    @DisplayName("The browser of a phone gets the colour that is at the top of the page, for both themes")
    void whenAPageRenders_thenItTellsTheBrowserItsColour(String path, String colour) throws Exception {
        // Whoever is logged in never sees the pages before that
        String html = mockMvc.perform(get(path).with(
                        "canvas".equals(colour) ? user(as(anna, UserRole.USER)) : anonymous()))
                .andReturn().getResponse().getContentAsString();
        String styles = Files.readString(Path.of("src/main/resources/static/css/tokens.css"));
        List<String> values = Pattern.compile("--" + colour + ": (#\\w+);").matcher(styles).results()
                .map(found -> found.group(1)).toList();

        assertThat(values).as("light and dark").hasSize(2);
        assertThat(html).containsOnlyOnce("name=\"theme-color\"")
                .contains("content=\"%s\" data-dark=\"%s\"".formatted(values.get(0), values.get(1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/login", "/register", "/css/tokens.css", "/js/theme.js", "/js/app.js",
            "/images/icons.svg", "/fonts/onest-latin.woff2", "/favicon.svg"})
    @DisplayName("Everything the sign-in pages need loads without signing in")
    void whenNobodyIsSignedIn_thenPublicPagesAndAssetsLoad(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void whenNobodyIsSignedIn_thenPrivatePagesAskForTheLogin() throws Exception {
        mockMvc.perform(get("/home").accept("text/html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    @DisplayName("At the bottom of a phone there is room for five, and what is missing there is in the menu")
    void whenAPageRenders_thenAPhoneReachesEverythingFromIt() throws Exception {
        String html = page("/wallets", UserRole.USER);
        String bottom = html.substring(html.indexOf("<nav class=\"tabs\""));
        String menu = html.substring(html.indexOf("menu-panel"), html.indexOf("</header>"));

        assertThat(bottom).containsSubsequence("/home", "/wallets", "/transfers", "/cards", "/transactions")
                .doesNotContain("/analytics", "/exchange");
        assertThat(menu).contains("/analytics", "/exchange");
    }

    @Test
    @DisplayName("The home page shows the real balance and the person the money went to")
    void whenHome_thenBalanceAndLatestMovementsAreTheUsersOwn() throws Exception {
        String html = page("/home", UserRole.USER);

        assertThat(html).contains("€12", ".50", "boris99", "Vault Zero");
    }

    @Test
    void whenProfile_thenTheFormIsPrefilledAndTheAccountDataIsListed() throws Exception {
        String html = page("/users/" + anna.getId() + "/profile", UserRole.USER);

        assertThat(html).contains("name=\"firstName\"", "name=\"email\"", anna.getId().toString(), "Bulgaria");
    }

    @Test
    @DisplayName("Empty optional profile fields are left out, not rejected as too short")
    void whenProfileIsSavedWithOnlyAnEmail_thenItIsAccepted() throws Exception {
        mockMvc.perform(put("/users/" + anna.getId() + "/profile")
                        .param("firstName", "").param("lastName", " ").param("profilePicture", "")
                        .param("email", "anna@example.com")
                        .with(csrf()).with(user(as(anna, UserRole.USER))))
                .andExpect(redirectedUrl("/home"));

        forget();
        User saved = userService.getById(anna.getId());
        assertThat(saved.getEmail()).isEqualTo("anna@example.com");
        assertThat(saved.getFirstName()).isNull();
    }

    @Test
    @DisplayName("An e-mail address that belongs to someone else is a message at the field, not a server error")
    void whenProfileIsSavedWithATakenEmail_thenTheFormSaysSo() throws Exception {
        userService.updateProfile(EditProfileRequest.builder().email("shared@example.com").build(), boris.getId());
        forget();

        mockMvc.perform(put("/users/" + anna.getId() + "/profile").param("email", "shared@example.com")
                        .with(csrf()).with(user(as(anna, UserRole.USER))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("already used by another account")));
    }

    @Test
    @DisplayName("A taken username is a message at the field")
    void whenRegister_andTheUsernameIsTaken_thenTheFormSaysSo() throws Exception {
        mockMvc.perform(post("/register").with(csrf())
                        .param("username", "boris99").param("password", "river-77").param("country", "BULGARIA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("already taken")))
                .andExpect(content().string(containsString("value=\"boris99\"")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"anna boris", "<b>anna</b>", "anna99,boris", "anna\u202E2026"})
    @DisplayName("Others read a username as a name, so it cannot look like two of them or like part of a page")
    void whenRegister_andTheUsernameHasOtherSigns_thenTheFormSaysSo(String username) throws Exception {
        mockMvc.perform(post("/register").with(csrf())
                        .param("username", username).param("password", "river-77").param("country", "BULGARIA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Use only letters, digits, dots, dashes and underscores")));
    }

    @Test
    @DisplayName("Without a username, the form says how long one has to be, whichever rule is asked first")
    void whenRegister_andTheUsernameIsMissing_thenTheFormSaysWhatItHasToBe() throws Exception {
        Map<String, Object> page = mockMvc.perform(post("/register").with(csrf())
                        .param("username", "").param("password", "river-77").param("country", "BULGARIA"))
                .andExpect(status().isOk())
                .andReturn().getModelAndView().getModel();

        BindingResult problems = (BindingResult) page.get(BindingResult.MODEL_KEY_PREFIX + "registerRequest");

        assertThat(problems.getFieldErrors("username")).extracting(FieldError::getDefaultMessage)
                .containsOnly("Username must be between 6 and 20 characters");
    }

    @ParameterizedTest
    @ValueSource(strings = {"carla77", "\u0418\u0432\u0430\u043D77", "j\u00FCrgen.k_1-2"})
    void whenRegister_andTheUsernameIsFree_thenTheLoginPageFollows(String username) throws Exception {
        mockMvc.perform(post("/register").with(csrf())
                        .param("username", username).param("password", "river-77").param("country", "GERMANY"))
                .andExpect(redirectedUrl("/login"));
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            '',               Choose a password
            river-7,          Use at least 8 characters
            12345678,         This is easy to guess. Choose another one.
            hello carla77!!,  Leave out your username. It is the first that others try.
            """)
    void whenRegister_andThePasswordIsNoGood_thenTheFormSaysWhy(String password, String problem) throws Exception {
        mockMvc.perform(post("/register").with(csrf())
                        .param("username", "carla77").param("password", password).param("country", "BULGARIA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(problem)))
                .andExpect(content().string(not(containsString("value=\"river-7"))));
    }

    @Test
    @DisplayName("A password that is too long is refused. A field that cuts it off would let nobody in later")
    void whenRegister_andThePasswordIsTooLong_thenTheFormSaysSo() throws Exception {
        mockMvc.perform(get("/register")).andExpect(content().string(not(containsString("maxlength"))));

        mockMvc.perform(post("/register").with(csrf()).param("username", "carla77")
                        .param("password", "river-77".repeat(8) + "9").param("country", "BULGARIA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Use at most 64 characters")));
    }

    @Test
    @DisplayName("Whoever types a long password can look at it. The button is there for every field")
    void whenAPageAsksForAPassword_thenItCanBeShown() throws Exception {
        for (String path : List.of("/login", "/register")) {
            String html = mockMvc.perform(get(path)).andReturn().getResponse().getContentAsString();
            assertThat(html).containsSubsequence("type=\"password\"", "aria-label=\"Show password\"",
                    "aria-pressed=\"false\"", "data-reveal", "</form>");
        }

        String security = page("/security", UserRole.USER);
        assertThat(security.split("data-reveal", -1)).as("three to change it, one to confirm").hasSize(5);
    }

    @Test
    void whenLoginFailed_thenThePageSaysWhy() throws Exception {
        mockMvc.perform(get("/login").param("error", ""))
                .andExpect(content().string(containsString("Wrong username or password")));
    }

    @Test
    @DisplayName("The plans page shows the limits and prices the code applies")
    void whenPlans_thenLimitsAndPricesComeFromTheSamePlace() throws Exception {
        String monthly = page("/subscriptions", UserRole.USER);
        String yearly = page("/subscriptions?period=YEARLY", UserRole.USER);

        for (SubscriptionType plan : SubscriptionType.values()) {
            assertThat(monthly).contains(plan.getDisplayName());
        }
        assertThat(monthly).contains("Up to 5 wallets", "€49.99").doesNotContain("€499.99");
        assertThat(yearly).contains("€499.99");
    }

    @Test
    @DisplayName("The result of a transfer names both sides, and a failed one gives its reason")
    void whenTransactionResult_thenOutcomeIsExplained() throws Exception {
        TransferRequest tooMuch = TransferRequest.builder()
                .walletId(anna.getWallets().get(0).getId())
                .recipientUsername("boris99").amount(new BigDecimal("9000")).build();
        String id = walletService.transfer(anna, tooMuch).getId().toString();

        assertThat(page("/transactions/" + id, UserRole.USER))
                .contains("Not enough funds", "boris99", id)
                .doesNotContain("transaction.failureReason");
    }

    @Test
    void whenTheTransferFormIsIncomplete_thenEveryProblemIsNamedAtItsField() throws Exception {
        mockMvc.perform(post("/transfers").with(csrf()).with(user(as(anna, UserRole.USER)))
                        .param("walletId", "").param("recipientUsername", "").param("amount", "abc"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Choose a wallet")))
                .andExpect(content().string(containsString("Enter the username")))
                .andExpect(content().string(containsString("Enter an amount like 12.50")))
                .andExpect(content().string(not(containsString("Failed to convert"))));
    }

    @Test
    @DisplayName("No template still asks another site for fonts, icons or pictures")
    void whenTheSignInPagesRender_thenNothingIsLoadedFromOtherSites() throws Exception {
        for (String path : List.of("/", "/login", "/register")) {
            String html = mockMvc.perform(get(path)).andReturn().getResponse().getContentAsString();
            assertThat(EXTERNAL.matcher(html).results().map(found -> found.group()).toList()).as(path).isEmpty();
        }
    }
}
