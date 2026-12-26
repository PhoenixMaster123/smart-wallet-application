package app.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps anybody from trying out passwords and codes until one of them is right.
 * It counts for each account and not for each name that is typed, because the
 * database finds the same account under several spellings.
 */
@Component
public class LoginAttempts {

    private static final int ALLOWED = 5;

    private static final Duration PAUSE = Duration.ofMinutes(15);

    private record Unfinished(int attempts, Instant latest) {
    }

    private final Map<UUID, Unfinished> byUser = new ConcurrentHashMap<>();

    private final Clock clock;

    @Autowired
    public LoginAttempts(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts an attempt before anybody knows how it ends. Counted afterwards, many
     * of them could be made at the same time.
     *
     * @return false if it is one too many and may not be made
     */
    public boolean begin(UUID userId) {

        Instant now = clock.instant();

        return byUser.compute(userId, (id, before) -> {
            if (before == null || !now.isBefore(before.latest().plus(PAUSE))) {
                return new Unfinished(1, now);
            }
            // Those that are refused do not make the pause longer
            return new Unfinished(before.attempts() + 1, before.attempts() < ALLOWED ? now : before.latest());
        }).attempts() <= ALLOWED;
    }

    public void succeeded(UUID userId) {
        byUser.remove(userId);
    }
}
