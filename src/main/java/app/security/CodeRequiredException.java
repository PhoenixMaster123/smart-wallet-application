package app.security;

import lombok.Getter;
import org.springframework.security.core.AuthenticationException;

/** The password is right, but it was only the first of two steps. */
@Getter
public class CodeRequiredException extends AuthenticationException {

    private final UserData user;

    public CodeRequiredException(UserData user) {
        super("A code is needed as well");
        this.user = user;
    }
}
