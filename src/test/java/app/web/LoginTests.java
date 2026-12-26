package app.web;

import app.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

class LoginTests extends LoginPages {

    private final MockHttpSession session = new MockHttpSession();

    private User anna;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
    }

    @Test
    void whenTheRightPasswordIsEntered_thenTheHomePageFollows() throws Exception {
        String before = session.getId();

        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));

        assertSignedIn(session);
        assertThat(session.getId()).as("nobody can have prepared the session").isNotEqualTo(before);
    }

    @Test
    void whenThePasswordIsWrong_orNobodyHasThatName_thenTheAnswerIsTheSame() throws Exception {
        enterPassword(session, "anna2026", "321321").andExpect(redirectedUrl("/login?error"));
        enterPassword(session, "nobody99", PASSWORD).andExpect(redirectedUrl("/login?error"));

        assertThat(page("/login?error", session)).contains("Wrong username or password.");
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("After five wrong attempts, not even the right password helps for 15 minutes")
    void whenThereWereTooManyAttempts_thenLoggingInPauses() throws Exception {
        for (int i = 0; i < 5; i++) {
            enterPassword(new MockHttpSession(), "anna2026", "32132" + i).andExpect(redirectedUrl("/login?error"));
        }

        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login?wait"));
        assertThat(page("/login?wait", session)).contains("Too many wrong attempts. Wait 15 minutes");
        assertNotSignedIn(session);

        wait(Duration.ofMinutes(15));
        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));
    }

    @Test
    void whenSomebodyLogsIn_thenTheirEarlierMistakesAreForgotten() throws Exception {
        for (int i = 0; i < 3; i++) {
            enterPassword(session, "anna2026", "321321");
            enterPassword(session, "anna2026", "321321");
            enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));
        }
    }

    @Test
    @DisplayName("That an account is deactivated is only said to somebody who knows its password")
    void whenTheAccountIsDeactivated_thenThePasswordIsNotEnough() throws Exception {
        userService.switchStatus(anna.getId());
        forget();

        enterPassword(session, "anna2026", "321321").andExpect(redirectedUrl("/login?error"));
        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login?deactivated"));

        assertThat(page("/login?deactivated", session)).contains("This account is deactivated.");
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("With the second step on, the right password alone opens nothing")
    void whenTheSecondStepIsOn_thenACodeIsNeededToo() throws Exception {
        turnOnTwoStep(anna);

        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        assertThat(page("/login/code", session)).contains("name=\"code\"", "autocomplete=\"one-time-code\"");
        assertNotSignedIn(session);

        String before = session.getId();
        enterCode(session, code()).andExpect(redirectedUrl("/home"));
        assertSignedIn(session);
        assertThat(session.getId()).isNotEqualTo(before);
    }

    @Test
    void whenTheCodeIsWrong_thenThePageAsksAgain() throws Exception {
        turnOnTwoStep(anna);
        enterPassword(session, "anna2026", PASSWORD);

        enterCode(session, wrongCode()).andExpect(redirectedUrl("/login/code?error"));
        assertThat(page("/login/code?error", session)).contains("That code did not work.", "aria-invalid=\"true\"");
        enterCode(session, "").andExpect(redirectedUrl("/login/code?error"));
        assertNotSignedIn(session);

        // Many apps write a space in the middle
        enterCode(session, code().substring(0, 3) + " " + code().substring(3)).andExpect(redirectedUrl("/home"));
    }

    @Test
    void whenACodeWasUsed_thenItDoesNotWorkAgain() throws Exception {
        turnOnTwoStep(anna);
        enterPassword(session, "anna2026", PASSWORD);
        enterCode(session, code()).andExpect(redirectedUrl("/home"));

        MockHttpSession other = new MockHttpSession();
        enterPassword(other, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        enterCode(other, code()).andExpect(redirectedUrl("/login/code?error"));

        wait(Duration.ofSeconds(30));
        enterCode(other, code()).andExpect(redirectedUrl("/home"));
    }

    @Test
    void whenNoPasswordWasEntered_thenThereIsNoCodeToAskFor() throws Exception {
        turnOnTwoStep(anna);

        mockMvc.perform(get("/login/code").session(session)).andExpect(redirectedUrl("/login"));
        enterCode(session, code()).andExpect(redirectedUrl("/login?late"));
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("Wrong codes count like wrong passwords, and the right password does not start the count again")
    void whenCodesAreTriedOut_thenLoggingInPauses() throws Exception {
        turnOnTwoStep(anna);

        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        enterCode(session, wrongCode()).andExpect(redirectedUrl("/login/code?error"));
        enterCode(session, wrongCode()).andExpect(redirectedUrl("/login/code?error"));
        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login/code"));
        enterCode(session, wrongCode()).andExpect(redirectedUrl("/login/code?error"));

        enterCode(session, code()).andExpect(redirectedUrl("/login?wait"));
        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/login?wait"));
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("Whoever leaves the page for the code open cannot be followed by somebody else much later")
    void whenTheCodeTakesTooLong_thenThePasswordIsNeededAgain() throws Exception {
        turnOnTwoStep(anna);
        enterPassword(session, "anna2026", PASSWORD);

        wait(Duration.ofMinutes(5));

        enterCode(session, code()).andExpect(redirectedUrl("/login?late"));
        assertThat(page("/login?late", session)).contains("That took too long. Log in again.");
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("If the account changes between the two steps, the first one does not count any more")
    void whenTheAccountIsDeactivatedBeforeTheCode_thenItDoesNotHelp() throws Exception {
        turnOnTwoStep(anna);
        enterPassword(session, "anna2026", PASSWORD);

        userService.switchStatus(anna.getId());
        forget();

        enterCode(session, code()).andExpect(redirectedUrl("/login?ended"));
        assertThat(page("/login?ended", session)).contains(
                "You were logged out from another browser, or your account was changed. Log in again.");
        assertNotSignedIn(session);
    }

    @Test
    @DisplayName("Without the phone, a recovery code does the same. Each of them once")
    void whenThePhoneIsNotThere_thenARecoveryCodeHelpsOnce() throws Exception {
        List<String> recoveryCodes = turnOnTwoStep(anna);

        enterPassword(session, "anna2026", PASSWORD);
        enterCode(session, recoveryCodes.get(3)).andExpect(redirectedUrl("/home"));

        MockHttpSession other = new MockHttpSession();
        enterPassword(other, "anna2026", PASSWORD);
        enterCode(other, recoveryCodes.get(3)).andExpect(redirectedUrl("/login/code?error"));
        enterCode(other, recoveryCodes.get(0).replace(" ", "")).andExpect(redirectedUrl("/home"));

        assertThat(twoStepService.find(anna.getId()).orElseThrow().getRecoveryCodes()).hasSize(6);
    }

    @Test
    void whenACodeBelongsToSomebodyElse_thenItDoesNotHelp() throws Exception {
        List<String> ofAnna = turnOnTwoStep(anna);
        User boris = register("boris99");
        twoStepService.turnOn(boris.getId(), KEY, code());
        forget();

        enterPassword(session, "boris99", PASSWORD).andExpect(redirectedUrl("/login/code"));

        enterCode(session, ofAnna.get(0)).andExpect(redirectedUrl("/login/code?error"));
    }

    @Test
    @DisplayName("The address of the login page cannot put words into its mouth")
    void whenTheAddressCarriesAText_thenThePageDoesNotShowIt() throws Exception {
        assertThat(page("/login?loginAttemptMessage=Call+us&unknown=Call+us&error=Call+us", session))
                .doesNotContain("Call us");
    }
}
