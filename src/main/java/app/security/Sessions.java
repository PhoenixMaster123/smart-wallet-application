package app.security;

import app.device.model.Browser;
import app.exception.RejectedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.session.SessionDestroyedEvent;
import org.springframework.security.core.session.SessionIdChangedEvent;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Who is logged in, and in how many browsers. Known until the application is restarted. */
@Component
public class Sessions {

    private final SessionRegistry sessionRegistry;

    /** What the registry does not know about a session, by its ID. */
    private final Map<String, Login> logins = new ConcurrentHashMap<>();

    private record Login(UUID id, Browser browser, LocalDateTime since) {
    }

    @Autowired
    public Sessions(SessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    /** Somebody has logged in, and the session has the ID that it keeps. */
    public void begin(String sessionId, Browser browser) {
        logins.put(sessionId, new Login(UUID.randomUUID(), browser, LocalDateTime.now()));
    }

    @EventListener
    public void on(SessionIdChangedEvent event) {
        Login login = logins.remove(event.getOldSessionId());
        if (login != null) {
            logins.put(event.getNewSessionId(), login);
        }
    }

    @EventListener
    public void on(SessionDestroyedEvent event) {
        logins.remove(event.getId());
    }

    /** Where somebody is logged in: here first, then the others by when they were last used. */
    public List<Device> getAll(UUID userId, String sessionId) {
        return of(userId)
                .flatMap(session -> loginOf(session).map(login -> new Device(login.id(), login.browser(),
                        login.since(), lastUseOf(session), session.getSessionId().equals(sessionId))).stream())
                .sorted(Comparator.comparing(Device::here).thenComparing(Device::lastUsed).reversed())
                .toList();
    }

    private Optional<Login> loginOf(SessionInformation session) {
        return Optional.ofNullable(logins.get(session.getSessionId()));
    }

    private static LocalDateTime lastUseOf(SessionInformation session) {
        return LocalDateTime.ofInstant(session.getLastRequest().toInstant(), ZoneId.systemDefault());
    }

    /** Logs somebody out in one browser. */
    public Browser end(UUID userId, UUID deviceId) {
        // The same answer if it is over already and if it belongs to somebody else
        SessionInformation session = of(userId)
                .filter(own -> loginOf(own).filter(login -> login.id().equals(deviceId)).isPresent())
                .findFirst().orElseThrow(() -> new RejectedException("That browser is not logged in any more."));
        session.expireNow();

        return loginOf(session).map(Login::browser).orElseGet(() -> Browser.of(null));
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
