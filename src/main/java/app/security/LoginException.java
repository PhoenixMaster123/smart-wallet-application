package app.security;

import lombok.Getter;
import org.springframework.security.core.AuthenticationException;

/** Ends a login with something that the page can explain. */
@Getter
public class LoginException extends AuthenticationException {

    private final LoginProblem problem;

    public LoginException(LoginProblem problem) {
        super(problem.getMessage());
        this.problem = problem;
    }
}
