package app.security;

import app.twostep.service.TwoStepService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Objects;

/**
 * The second step of a login, for those who have turned it on: a code from their
 * authenticator app. The first one has left a {@link PendingLogin} in the session.
 */
@Component
public class CodeLogin extends AbstractHttpConfigurer<CodeLogin, HttpSecurity> {

    public static final String PAGE = "/login/code";

    private final UserDetailsService userDetailsService;
    private final TwoStepService twoStepService;
    private final LoginAttempts loginAttempts;
    private final LoginFailureHandler failureHandler;
    private final Clock clock;

    @Autowired
    public CodeLogin(UserDetailsService userDetailsService, TwoStepService twoStepService,
                     LoginAttempts loginAttempts, LoginFailureHandler failureHandler, Clock clock) {
        this.userDetailsService = userDetailsService;
        this.twoStepService = twoStepService;
        this.loginAttempts = loginAttempts;
        this.failureHandler = failureHandler;
        this.clock = clock;
    }

    /**
     * Gives its filter what the one of the form login gets: a fresh session, where to remember the login,
     * and where it leads.
     */
    @Override
    public void configure(HttpSecurity http) {

        SavedRequestAwareAuthenticationSuccessHandler successHandler =
                new SavedRequestAwareAuthenticationSuccessHandler();
        successHandler.setDefaultTargetUrl("/home");
        successHandler.setRequestCache(http.getSharedObject(RequestCache.class));

        CodeFilter filter = new CodeFilter();
        filter.setAuthenticationSuccessHandler(successHandler);
        filter.setAuthenticationFailureHandler(failureHandler);
        filter.setSessionAuthenticationStrategy(http.getSharedObject(SessionAuthenticationStrategy.class));
        filter.setSecurityContextRepository(http.getSharedObject(SecurityContextRepository.class));

        http.addFilterAfter(filter, UsernamePasswordAuthenticationFilter.class);
    }

    private UserData finish(PendingLogin pending, String code) {

        if (pending == null || pending.isOver(clock.instant())) {
            throw new LoginException(LoginProblem.TOO_LATE);
        }

        UserData user = pending.user();

        // Another password, another role or deactivated: then the first step was done by a different account
        if (!user.equals(userDetailsService.loadUserByUsername(user.getUsername()))) {
            throw new LoginException(LoginProblem.ACCOUNT_CHANGED);
        }
        if (!loginAttempts.begin(user.getUserId())) {
            throw new LoginException(LoginProblem.TOO_MANY_ATTEMPTS);
        }
        if (!twoStepService.accepts(user.getUserId(), code)) {
            throw new LoginException(LoginProblem.WRONG_CODE);
        }
        loginAttempts.succeeded(user.getUserId());

        return user;
    }

    private final class CodeFilter extends AbstractAuthenticationProcessingFilter {

        private CodeFilter() {
            super(new AntPathRequestMatcher(PAGE, "POST"));
        }

        @Override
        public Authentication attemptAuthentication(HttpServletRequest request, HttpServletResponse response) {

            HttpSession session = request.getSession();
            UserData user = finish((PendingLogin) session.getAttribute(PendingLogin.ATTRIBUTE),
                    Objects.toString(request.getParameter("code"), ""));
            session.removeAttribute(PendingLogin.ATTRIBUTE);

            return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        }
    }
}
