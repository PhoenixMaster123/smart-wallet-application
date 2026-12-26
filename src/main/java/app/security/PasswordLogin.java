package app.security;

import app.twostep.service.TwoStepService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The first step of a login: username and password. For those who have turned on
 * the second one, it never ends with somebody being logged in.
 */
@Component
public class PasswordLogin extends ProviderManager {

    @Autowired
    public PasswordLogin(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder,
                         LoginAttempts loginAttempts, TwoStepService twoStepService) {
        super(new Provider(userDetailsService, passwordEncoder, loginAttempts, twoStepService));
    }

    private static final class Provider extends DaoAuthenticationProvider {

        private final LoginAttempts loginAttempts;
        private final TwoStepService twoStepService;

        private Provider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder,
                         LoginAttempts loginAttempts, TwoStepService twoStepService) {
            super(passwordEncoder);
            this.loginAttempts = loginAttempts;
            this.twoStepService = twoStepService;
            setUserDetailsService(userDetailsService);
            // Whether an account is deactivated is only for those to know who have its password
            setPreAuthenticationChecks(user -> { });
        }

        @Override
        protected void additionalAuthenticationChecks(UserDetails details,
                                                      UsernamePasswordAuthenticationToken typed) {
            UserData user = (UserData) details;

            if (!loginAttempts.begin(user.getUserId())) {
                throw new LoginException(LoginProblem.TOO_MANY_ATTEMPTS);
            }
            super.additionalAuthenticationChecks(user, typed);
            if (!user.isEnabled()) {
                throw new LoginException(LoginProblem.DEACTIVATED);
            }
            if (twoStepService.isOn(user.getUserId())) {
                throw new CodeRequiredException(user);
            }
            loginAttempts.succeeded(user.getUserId());
        }
    }
}
