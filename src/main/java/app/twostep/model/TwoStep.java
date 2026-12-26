package app.twostep.model;

import app.user.model.User;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The second step of a login: after the password, a code from the authenticator
 * app of its owner. Whoever has not turned it on has none.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
public class TwoStep {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    /** Of the {@link AuthenticatorKey}. Codes cannot be calculated from a hash of it, so it is readable. */
    @Column(nullable = false)
    private byte[] secret;

    /** The latest code that was used, by its number. */
    @Column(nullable = false)
    private long usedStep;

    /** Hashed like a password. Each of them can stand in for a code from the app once. */
    @Builder.Default
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "recovery_code")
    @Column(name = "code", nullable = false)
    private Set<String> recoveryCodes = new HashSet<>();

    @Column(nullable = false)
    private LocalDateTime createdOn;

    /**
     * Whether the app shows this code now, give or take one, because the clock of a
     * phone is not always exact. Once a code was used, it and those before it are not
     * accepted any more.
     */
    public boolean accepts(String code, Instant now) {

        AuthenticatorKey key = new AuthenticatorKey(secret);
        long current = AuthenticatorKey.stepAt(now);

        for (long step = Math.max(current - 1, usedStep + 1); step <= current + 1; step++) {
            if (key.codeFor(step).equals(code)) {
                usedStep = step;
                return true;
            }
        }
        return false;
    }
}
