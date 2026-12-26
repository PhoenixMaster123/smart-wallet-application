package app.security;

import app.device.model.Browser;
import app.device.service.KnownBrowsers;
import app.user.model.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.savedrequest.NullRequestCache;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
public class LoginSuccessHandlerUTest {

    @Mock
    private Sessions sessions;

    @Mock
    private KnownBrowsers knownBrowsers;

    @Test
    @DisplayName("Whoever presses the button twice is logged in, although only one of the two can store the browser")
    void whenTheBrowserWasStoredInTheMeantime_thenTheLoginGoesOn() throws Exception {
        UserData anna = new UserData(UUID.randomUUID(), "anna2026", "secret", UserRole.USER, true);
        Authentication login = UsernamePasswordAuthenticationToken.authenticated(anna, null, anna.getAuthorities());
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        doThrow(new DataIntegrityViolationException("The same browser twice"))
                .when(knownBrowsers).loggedIn(any(), any(), any());

        new LoginSuccessHandler(sessions, knownBrowsers, new NullRequestCache())
                .onAuthenticationSuccess(request, response, login);

        assertThat(response.getRedirectedUrl()).isEqualTo("/home");
        assertThat(response.getCookie("browser")).isNotNull();
        verify(sessions).begin(request.getSession().getId(), Browser.of(null));
    }
}
