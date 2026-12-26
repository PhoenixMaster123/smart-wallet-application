package app.web;

import app.twostep.model.AuthenticatorKey;
import app.twostep.service.TwoStepService;
import app.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What tests need to log in for real: sessions, and a clock that only they move. */
abstract class LoginPages extends SignedInPages {

    protected static final String PASSWORD = "123123";

    protected static final AuthenticatorKey KEY =
            new AuthenticatorKey("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @MockitoBean
    private Clock clock;

    @Autowired
    protected TwoStepService twoStepService;

    private Instant now;

    @BeforeEach
    void stopTheClock() {
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        now = Instant.parse("2026-12-26T10:00:10Z");
        when(clock.instant()).thenAnswer(call -> now);
    }

    protected void wait(Duration time) {
        now = now.plus(time);
    }

    /** What the app of a person with this key shows now. */
    protected String code() {
        return codeOf(KEY, Duration.ZERO);
    }

    protected String codeOf(AuthenticatorKey key, Duration later) {
        return key.codeFor(AuthenticatorKey.stepAt(now.plus(later)));
    }

    /** The digits are right and only one of them is not, whatever the time is. */
    protected String wrongCode() {
        String code = code();
        return code.substring(0, 5) + (char) ('0' + (code.charAt(5) - '0' + 5) % 10);
    }

    /** Turns the second step on. By the time this returns, the app shows the next code. */
    protected List<String> turnOnTwoStep(User account) {
        List<String> recoveryCodes = twoStepService.turnOn(account.getId(), KEY, code());
        forget();
        wait(Duration.ofSeconds(30));
        return recoveryCodes;
    }

    protected ResultActions enterPassword(MockHttpSession session, String username, String password) throws Exception {
        return submit(post("/login").param("username", username).param("password", password), session);
    }

    protected ResultActions enterCode(MockHttpSession session, String code) throws Exception {
        return submit(post("/login/code").param("code", code), session);
    }

    /** The session of somebody who has logged in with no more than the password. */
    protected MockHttpSession logIn(User account) throws Exception {
        MockHttpSession session = new MockHttpSession();
        enterPassword(session, account.getUsername(), PASSWORD).andExpect(redirectedUrl("/home"));
        return session;
    }

    protected ResultActions submit(MockHttpServletRequestBuilder form, MockHttpSession session) throws Exception {
        ResultActions result = mockMvc.perform(form.session(session).with(csrf()));
        forget();
        return result;
    }

    /** Sends a form and returns the page that the browser shows after it. */
    protected String submitAndFollow(MockHttpServletRequestBuilder form, MockHttpSession session) throws Exception {
        MvcResult sent = submit(form, session).andExpect(status().is3xxRedirection()).andReturn();
        return page(sent.getResponse().getRedirectedUrl(), session);
    }

    protected String page(String path, MockHttpSession session) throws Exception {
        return mockMvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    protected void assertSignedIn(MockHttpSession session) throws Exception {
        mockMvc.perform(get("/home").session(session)).andExpect(status().isOk());
    }

    protected void assertNotSignedIn(MockHttpSession session) throws Exception {
        assertThat(mockMvc.perform(get("/home").session(session)).andReturn().getResponse().getRedirectedUrl())
                .contains("/login");
    }
}
