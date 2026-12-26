package app.web;

import app.twostep.model.AuthenticatorKey;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.view.RejectedForm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

class SecurityPagesTests extends LoginPages {

    private static final Pattern RECOVERY_CODE = Pattern.compile(">(\\d{5} \\d{5})<");

    private static final Pattern KEY_TO_TYPE = Pattern.compile("data-copy=\"([A-Z2-7]{32})\"");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User anna;

    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        anna = register("anna2026");
        session = logIn(anna);
    }

    @Test
    void whenSomebodyOpensThePage_thenItIsInTheirMenu_andSaysThatTheSecondStepIsOff() throws Exception {
        assertThat(page("/home", session)).contains("href=\"/security\"");
        assertThat(page("/security", session)).contains("Two-step login", ">Off<", "Set up")
                .doesNotContain("Turn off", "Recovery codes");
    }

    @Test
    @DisplayName("The profile leads to the page. The profile of somebody else, which an admin can open, does not")
    void whenTheProfileIsOpen_thenThePasswordCanBeChangedFromThere() throws Exception {
        User boris = register("boris99");
        String own = page("/users/" + anna.getId() + "/profile", session);
        String other = page("/users/" + boris.getId() + "/profile", anna, UserRole.ADMIN);

        assertThat(own).contains("href=\"/security\">Change password</a>");
        assertThat(other).contains("boris99").doesNotContain("Change password");
    }

    @Test
    void whenThePasswordIsChanged_thenOnlyTheNewOneWorks() throws Exception {
        assertThat(submitAndFollow(password(PASSWORD, "river-77", "river-77"), session))
                .contains("Your password is changed. You are logged out everywhere else.");

        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl("/login?error"));
        enterPassword(new MockHttpSession(), "anna2026", "river-77").andExpect(redirectedUrl("/home"));
    }

    @Test
    @DisplayName("Whoever has got hold of the old password is logged out. The browser it is changed in stays")
    void whenThePasswordIsChanged_thenTheOtherSessionsEnd() throws Exception {
        MockHttpSession phone = logIn(anna);
        MockHttpSession ofBoris = logIn(register("boris99"));
        assertSignedIn(phone);
        String before = session.getId();

        submit(password(PASSWORD, "river-77", "river-77"), session);

        mockMvc.perform(get("/home").session(phone)).andExpect(redirectedUrl("/login?ended"));
        assertSignedIn(session);
        assertSignedIn(ofBoris);
        assertThat(session.getId()).as("a copy of the cookie is worth nothing").isNotEqualTo(before);
    }

    @Test
    void whenTheSecondStepIsOn_thenItsSessionsEndAsWell() throws Exception {
        turnOnTwoStep(anna);
        MockHttpSession phone = new MockHttpSession();
        enterPassword(phone, "anna2026", PASSWORD);
        enterCode(phone, code()).andExpect(redirectedUrl("/home"));

        submit(password(PASSWORD, "river-77", "river-77"), session);

        mockMvc.perform(get("/home").session(phone)).andExpect(redirectedUrl("/login?ended"));
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            321321, river-77, river-77, This is not your password.
            '',     river-77, river-77, Enter your current password
            123123, river-7,  river-7,  Use at least 8 characters
            123123, password, password, This is easy to guess. Choose another one.
            123123, river-77, river-78, This is not the same as the new password.
            123123, river-77, '',       This is not the same as the new password.
            123123, ANNA2026!, ANNA2026!, Leave out your username. It is the first that others try.
            """)
    @DisplayName("A form that is turned down says why, changes nothing and does not send the passwords back")
    void whenThePasswordCannotBeChanged_thenTheFormSaysWhy(String current, String wanted, String repeated,
                                                           String problem) throws Exception {
        String html = submitAndFollow(password(current, wanted, repeated), session);

        assertThat(html).contains(problem, "aria-invalid=\"true\"")
                .doesNotContain("river-7", "321321", "value=\"123123\"");
        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));
    }

    @Test
    @DisplayName("A password from before the rules still works. Whoever changes it can only choose one that follows them")
    void whenThePasswordIsTheSameAgain_thenNothingIsChanged() throws Exception {
        submitAndFollow(password(PASSWORD, "river-77", "river-77"), session);

        assertThat(submitAndFollow(password("river-77", "river-77", "river-77"), session))
                .contains("This is the current one. Choose another password.");
        assertThat(submitAndFollow(password("river-77", PASSWORD, PASSWORD), session))
                .contains("Use at least 8 characters");
    }

    @Test
    @DisplayName("What was typed as a password is not even kept until the form is shown again")
    void whenThePasswordCannotBeChanged_thenTheSessionDoesNotKnowIt() throws Exception {
        RejectedForm form = (RejectedForm) submit(password("321321", "river-77", "river-78"), session)
                .andReturn().getFlashMap().get(DialogForms.REJECTED);

        assertThat(form.isFor("password")).isTrue();
        assertThat(List.of("currentPassword", "newPassword", "repeatedPassword"))
                .allSatisfy(field -> assertThat(form.value("password", field, "")).isNull());
    }

    @Test
    void whenThePasswordIsRight_thenEarlierMistakesAreForgotten() throws Exception {
        for (int i = 0; i < 3; i++) {
            submitAndFollow(post("/security/two-step").param("password", "321321"), session);
            submitAndFollow(post("/security/two-step").param("password", "321321"), session);
            submit(post("/security/two-step").param("password", PASSWORD), session)
                    .andExpect(redirectedUrl("/security/two-step"));
        }
    }

    @Test
    @DisplayName("An open browser is no way to try out passwords either")
    void whenPasswordsAreTriedOutOnThePage_thenItStops() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(submitAndFollow(password("32132" + i, "river-77", "river-77"), session))
                    .contains("This is not your password.");
        }

        assertThat(submitAndFollow(password(PASSWORD, "river-77", "river-77"), session))
                .contains("Too many wrong attempts. Wait 15 minutes, then try again.");
        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl("/login?wait"));
        assertSignedIn(session);
    }

    @Test
    @DisplayName("Setting it up begins with the password. Then the page has the key as a picture, a link and a text")
    void whenTheSetUpBegins_thenThePageShowsTheKey() throws Exception {
        String html = submitAndFollow(post("/security/two-step").param("password", PASSWORD), session);

        String key = keyOn(html);
        assertThat(html).contains("<path d=\"M", "name=\"code\"",
                "href=\"otpauth://totp/Smart%20Wallet:anna2026?secret=" + key + "&amp;issuer=Smart%20Wallet\"");
        assertThat(keyOn(page("/security/two-step", session))).as("after a reload").isEqualTo(key);
        assertThat(twoStepService.isOn(anna.getId())).as("not yet").isFalse();
    }

    @Test
    void whenThePasswordIsWrong_thenTheSetUpDoesNotBegin() throws Exception {
        assertThat(submitAndFollow(post("/security/two-step").param("password", "321321"), session))
                .contains("This is not your password.", "id=\"set-up\"", "data-open-now=\"true\"")
                .doesNotContain("321321");
        assertThat(submitAndFollow(post("/security/two-step").param("password", ""), session))
                .contains("Enter your password");

        mockMvc.perform(get("/security/two-step").session(session)).andExpect(redirectedUrl("/security"));
        submit(patch("/security/two-step").param("code", "123456"), session).andExpect(redirectedUrl("/security"));
    }

    @Test
    @DisplayName("Only a code from the app turns it on. Then the recovery codes are shown, this one time")
    void whenTheCodeIsRight_thenTheSecondStepIsOn() throws Exception {
        String key = keyOn(submitAndFollow(post("/security/two-step").param("password", PASSWORD), session));

        assertThat(submitAndFollow(patch("/security/two-step").param("code", "12345"), session))
                .contains("That code did not work.").contains(key);
        assertThat(submitAndFollow(patch("/security/two-step").param("code", ""), session)).contains("Enter the code");
        assertThat(twoStepService.isOn(anna.getId())).isFalse();

        String html = submitAndFollow(patch("/security/two-step").param("code", codeOf(key)), session);

        assertThat(html).contains(">On<", "<dd>8 left</dd>", "Turn off").doesNotContain("Set up");
        List<String> recoveryCodes = recoveryCodesOn(html);
        assertThat(recoveryCodes).hasSize(8).doesNotHaveDuplicates();
        assertThat(recoveryCodesOn(page("/security", session))).as("a second time").isEmpty();

        MockHttpSession phone = new MockHttpSession();
        enterPassword(phone, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        enterCode(phone, recoveryCodes.get(7)).andExpect(redirectedUrl("/home"));
        assertThat(page("/security", phone)).contains("<dd>7 left</dd>");
    }

    @Test
    void whenTheSecondStepIsOn_thenItCannotBeSetUpAgain() throws Exception {
        submit(post("/security/two-step").param("password", PASSWORD), session);
        turnOnTwoStep(anna);

        mockMvc.perform(get("/security/two-step").session(session)).andExpect(redirectedUrl("/security"));
        assertThat(submitAndFollow(patch("/security/two-step").param("code", code()), session))
                .contains("Two-step login is already on.");
    }

    @Test
    @DisplayName("Whoever reads the database finds no recovery code in it")
    void whenTheSecondStepIsOn_thenTheRecoveryCodesAreHashed() {
        List<String> recoveryCodes = turnOnTwoStep(anna);

        List<String> stored = jdbcTemplate.queryForList("select code from recovery_code", String.class);

        assertThat(stored).hasSize(8).allSatisfy(code -> assertThat(code).startsWith("$2"))
                .doesNotContainAnyElementsOf(recoveryCodes);
    }

    @Test
    void whenItIsTurnedOff_thenThePasswordIsEnoughAgain() throws Exception {
        turnOnTwoStep(anna);

        assertThat(submitAndFollow(delete("/security/two-step").param("password", "321321"), session))
                .contains("This is not your password.").contains(">On<");
        assertThat(submitAndFollow(delete("/security/two-step").param("password", PASSWORD), session))
                .contains("Two-step login is off.").contains(">Off<");

        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));
        assertThat(jdbcTemplate.queryForObject("select count(*) from recovery_code", Integer.class)).isZero();
        turnOnTwoStep(anna);
    }

    @Test
    @DisplayName("A key is for one set-up. The next one begins with the password and has a new key")
    void whenItIsTurnedOnAgain_thenTheOldKeyIsGone() throws Exception {
        String key = keyOn(submitAndFollow(post("/security/two-step").param("password", PASSWORD), session));
        submit(patch("/security/two-step").param("code", codeOf(key)), session);
        submit(delete("/security/two-step").param("password", PASSWORD), session);
        assertThat(twoStepService.isOn(anna.getId())).isFalse();

        mockMvc.perform(get("/security/two-step").session(session)).andExpect(redirectedUrl("/security"));
        assertThat(keyOn(submitAndFollow(post("/security/two-step").param("password", PASSWORD), session)))
                .isNotEqualTo(key);
    }

    @Test
    @DisplayName("New recovery codes replace all the old ones")
    void whenThereAreNewRecoveryCodes_thenTheOldOnesDoNotWork() throws Exception {
        List<String> old = turnOnTwoStep(anna);

        assertThat(submitAndFollow(put("/security/two-step/recovery-codes").param("password", "321321"), session))
                .contains("This is not your password.");
        List<String> fresh = recoveryCodesOn(submitAndFollow(
                put("/security/two-step/recovery-codes").param("password", PASSWORD), session));

        assertThat(fresh).hasSize(8).doesNotContainAnyElementsOf(old);
        MockHttpSession phone = new MockHttpSession();
        enterPassword(phone, "anna2026", PASSWORD);
        enterCode(phone, old.get(0)).andExpect(redirectedUrl("/login/code?error"));
        enterCode(phone, fresh.get(0)).andExpect(redirectedUrl("/home"));
    }

    @Test
    void whenItIsOff_thenThereIsNothingToTurnOffOrToRecover() throws Exception {
        assertThat(submitAndFollow(delete("/security/two-step").param("password", PASSWORD), session))
                .contains("Two-step login is off.");
        assertThat(submitAndFollow(
                put("/security/two-step/recovery-codes").param("password", PASSWORD), session))
                .contains("Two-step login is off, so there are no recovery codes.");
    }

    @ParameterizedTest
    @CsvSource({"status, /login?deactivated", "role, /home"})
    @DisplayName("What an admin changes about somebody applies at once, not when they log in the next time")
    void whenAnAdminChangesAnAccount_thenItIsLoggedOut(String what, String next) throws Exception {
        User boris = register("boris99");
        MockHttpSession ofBoris = logIn(boris);

        mockMvc.perform(patch("/users/{id}/{what}", anna.getId(), what)
                .with(csrf()).with(user(as(boris, UserRole.ADMIN)))).andExpect(redirectedUrl("/users"));
        forget();

        mockMvc.perform(get("/home").session(session)).andExpect(redirectedUrl("/login?ended"));
        enterPassword(new MockHttpSession(), "anna2026", PASSWORD).andExpect(redirectedUrl(next));
        assertSignedIn(ofBoris);
    }

    private static MockHttpServletRequestBuilder password(String current, String wanted, String repeated) {
        return put("/security/password").param("currentPassword", current).param("newPassword", wanted)
                .param("repeatedPassword", repeated);
    }

    private static String keyOn(String html) {
        return KEY_TO_TYPE.matcher(html).results().map(found -> found.group(1)).findFirst().orElseThrow();
    }

    private static List<String> recoveryCodesOn(String html) {
        return RECOVERY_CODE.matcher(html).results().map((MatchResult found) -> found.group(1)).toList();
    }

    /** What an app shows after somebody has typed this key into it. */
    private String codeOf(String key) {
        String signs = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        StringBuilder bits = new StringBuilder();
        key.chars().map(signs::indexOf)
                .forEach(value -> bits.append(Integer.toBinaryString(value + 32).substring(1)));
        byte[] secret = new byte[bits.length() / 8];
        for (int i = 0; i < secret.length; i++) {
            secret[i] = (byte) Integer.parseInt(bits.substring(8 * i, 8 * i + 8), 2);
        }
        return codeOf(new AuthenticatorKey(secret), Duration.ZERO);
    }
}
