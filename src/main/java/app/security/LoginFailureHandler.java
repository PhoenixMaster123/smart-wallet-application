package app.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;

/** Where somebody goes on who is not logged in: to the second step, or to the page that says what was wrong. */
@Component
public class LoginFailureHandler implements AuthenticationFailureHandler {

    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    private final Clock clock;

    @Autowired
    public LoginFailureHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException reason) throws IOException {

        String page = LoginProblem.WRONG_PASSWORD.getPage();

        if (reason instanceof CodeRequiredException passwordWasRight) {
            remember(request, passwordWasRight.getUser());
            page = CodeLogin.PAGE;
        } else if (reason instanceof LoginException explained) {
            page = explained.getProblem().getPage();
        }
        redirectStrategy.sendRedirect(request, response, page);
    }

    private void remember(HttpServletRequest request, UserData user) {
        HttpSession session = request.getSession();
        // Nobody else can know the new one, in case this session was prepared by somebody
        request.changeSessionId();
        session.setAttribute(PendingLogin.ATTRIBUTE, new PendingLogin(user, clock.instant()));
    }
}
