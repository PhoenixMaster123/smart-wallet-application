package app.device.service;

import app.device.model.Browser;
import app.device.model.KnownBrowser;
import app.device.repository.KnownBrowserRepository;
import app.event.AccountClosed;
import app.event.NewBrowserUsed;
import app.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** Knows in which browsers somebody has logged in before, so that they are told about another one. */
@Service
public class KnownBrowsers {

    /** Counted from the latest login. */
    public static final Duration REMEMBERED = Duration.ofDays(365);

    private final KnownBrowserRepository browserRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public KnownBrowsers(KnownBrowserRepository browserRepository, UserRepository userRepository,
                         ApplicationEventPublisher eventPublisher) {
        this.browserRepository = browserRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    /** @param token what the browser has kept since an earlier login, or keeps from now on */
    @Transactional
    public void loggedIn(UUID userId, String token, Browser browser) {

        LocalDateTime now = LocalDateTime.now();
        String hash = hash(token);
        Optional<KnownBrowser> known = browserRepository.findByOwnerIdAndToken(userId, hash);
        // Everybody has a first one, so there is nothing to tell about it
        boolean news = known.isEmpty() && browserRepository.existsByOwnerId(userId);

        KnownBrowser used = known.orElseGet(() -> KnownBrowser.builder()
                .owner(userRepository.getReferenceById(userId)).token(hash).build());
        used.setName(browser.toString());
        used.setLastLogin(now);
        browserRepository.save(used);
        browserRepository.deleteAllByOwnerIdAndLastLoginBefore(userId, now.minus(REMEMBERED));

        if (news) {
            eventPublisher.publishEvent(new NewBrowserUsed(used.getId(), browser));
        }
    }

    @EventListener
    public void on(AccountClosed event) {
        browserRepository.deleteAllByOwnerId(event.userId());
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has it", e);
        }
    }
}
