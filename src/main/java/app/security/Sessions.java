package app.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.stream.Stream;

/** Who is logged in, and in how many browsers. Known until the application is restarted. */
@Component
public class Sessions {

    private final SessionRegistry sessionRegistry;

    @Autowired
    public Sessions(SessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    /** Logs somebody out everywhere. */
    public void end(UUID userId) {
        of(userId).forEach(SessionInformation::expireNow);
    }

    /** Logs somebody out everywhere but here. */
    public void endOthers(UUID userId, String sessionId) {
        of(userId).filter(session -> !session.getSessionId().equals(sessionId))
                .forEach(SessionInformation::expireNow);
    }

    private Stream<SessionInformation> of(UUID userId) {
        return sessionRegistry.getAllPrincipals().stream()
                .filter(principal -> principal instanceof UserData user && user.getUserId().equals(userId))
                .flatMap(principal -> sessionRegistry.getAllSessions(principal, false).stream());
    }
}
