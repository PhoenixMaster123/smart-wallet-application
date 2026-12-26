package app.security;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;

/**
 * Somebody has entered the right password but no code yet, so nobody is logged in.
 * Only the session of that browser knows about it.
 */
public record PendingLogin(UserData user, Instant since) implements Serializable {

    /** Its name in the session. */
    public static final String ATTRIBUTE = "pendingLogin";

    private static final Duration VALID = Duration.ofMinutes(5);

    public boolean isOver(Instant now) {
        return !now.isBefore(since.plus(VALID));
    }
}
