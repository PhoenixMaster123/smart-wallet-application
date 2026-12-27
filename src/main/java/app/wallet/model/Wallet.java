package app.wallet.model;

import app.user.model.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class Wallet {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Of two people who share it, the one who has been in it longer. Null if everybody has left it. */
    @ManyToOne
    // Not in the same query, or whoever locks a wallet would lock its people as well, and their other wallets
    @Fetch(FetchMode.SELECT)
    private User owner;

    /** Who else can use it. Null if nobody can. */
    @ManyToOne
    @Fetch(FetchMode.SELECT)
    private User partner;

    /** Who could join it, but has not answered yet. */
    @ManyToOne(fetch = FetchType.LAZY)
    private User invited;

    /** Null if it is for one person. It stays if only one of the two is in it. */
    private LocalDateTime sharedOn;

    /** When its owner has joined it. Null if they have opened it. */
    private LocalDateTime ownerSince;

    private LocalDateTime partnerSince;

    @Column
    private String nickname;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private WalletStatus status;

    @Column(nullable = false)
    private BigDecimal balance;

    @Column(nullable = false)
    private Currency currency;

    private boolean main;

    /** The pocket that gets the change of card payments. Null if they are not rounded up. */
    private UUID roundUpsInto;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    @Column(nullable = false)
    private LocalDateTime updatedOn;

    public boolean hasMoney() {
        return balance.signum() > 0;
    }

    /** Whether it is for two people. */
    public boolean isShared() {
        return sharedOn != null;
    }

    public boolean isUsedBy(UUID personId) {
        return Stream.of(owner, partner)
                .filter(Objects::nonNull).anyMatch(person -> person.getId().equals(personId));
    }

    /** Who shares it with this person. Empty as long as nobody else is in it. */
    public Optional<User> getOther(UUID personId) {
        return Stream.of(owner, partner)
                .filter(Objects::nonNull).filter(person -> !person.getId().equals(personId)).findFirst();
    }

    /** What was before somebody has joined is not their business. */
    public LocalDateTime getSince(UUID personId) {
        LocalDateTime joined = owner.getId().equals(personId) ? ownerSince : partnerSince;

        return joined == null ? createdOn : joined;
    }
}
