package app.user.model;

import app.language.Language;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionType;
import app.wallet.model.Wallet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    private String firstName;

    private String lastName;

    private String profilePicture;

    @Column(unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    private Country country;

    /** The one that somebody has chosen. Null if they get the pages in the language that their browser asks for. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private Language language;

    private boolean active;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    @Column(nullable = false)
    private LocalDateTime updatedOn;

    /** When its owner has left for good. Null as long as somebody has the account. */
    private LocalDateTime closedOn;

    @Builder.Default
    @OneToMany(fetch = FetchType.EAGER, mappedBy = "owner")
    @OrderBy("createdOn DESC")
    private List<Subscription> subscriptions = new ArrayList<>();

    @Builder.Default
    @OneToMany(fetch = FetchType.EAGER, mappedBy = "owner")
    @OrderBy("main DESC, sharedOn ASC, createdOn ASC")
    private List<Wallet> wallets = new ArrayList<>();

    /** What somebody else has opened for the two of them. */
    @Builder.Default
    @OneToMany(fetch = FetchType.EAGER, mappedBy = "partner")
    private List<Wallet> joined = new ArrayList<>();

    /** Every wallet this user can use: the main one first, and at the end what they share with somebody. */
    public List<Wallet> getWallets() {
        return joined == null || joined.isEmpty() ? wallets
                : Stream.concat(wallets.stream(), joined.stream()).toList();
    }

    /** Those that nobody else can use. */
    public List<Wallet> getOwnWallets() {
        return wallets.stream().filter(Predicate.not(Wallet::isShared)).toList();
    }

    /** The plan the user is on: the newest subscription comes first. */
    public SubscriptionType getPlan() {
        return subscriptions.isEmpty() ? SubscriptionType.DEFAULT : subscriptions.get(0).getType();
    }

    /** Money from others arrives there, and plans are paid from it. There is always exactly one. */
    public Wallet getMainWallet() {
        return wallets.stream().filter(Wallet::isMain).findFirst()
                .orElseThrow(() -> new IllegalStateException("User %s has no main wallet".formatted(id)));
    }

    public boolean isClosed() {
        return closedOn != null;
    }

    public boolean isMultiCurrency() {
        return getWallets().stream().map(Wallet::getCurrency).distinct().count() > 1;
    }
}
