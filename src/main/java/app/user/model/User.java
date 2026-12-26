package app.user.model;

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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
    @OrderBy("main DESC, createdOn ASC")
    private List<Wallet> wallets = new ArrayList<>();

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
        return wallets.stream().map(Wallet::getCurrency).distinct().count() > 1;
    }
}
