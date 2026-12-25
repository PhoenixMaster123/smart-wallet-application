package app.card.model;

import app.user.model.User;
import app.wallet.model.Wallet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A made-up card that pays from one of its owner's wallets. No card network is connected. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class Card {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private User owner;

    /** Where the money for its payments comes from. */
    @ManyToOne(optional = false)
    private Wallet wallet;

    @Column(nullable = false, length = 30)
    private String name;

    /** All there is of its number. A full one does not exist. */
    @Column(nullable = false, length = 4)
    private String lastFour;

    @Enumerated(EnumType.STRING)
    // As text: a column type that lists the values would refuse every new one
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private CardColour colour;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private CardStatus status;

    /** Stops working after its first payment. */
    private boolean singleUse;

    /** The most it may pay in a calendar month, in the currency of its wallet. Null if there is no limit. */
    private BigDecimal monthlyLimit;

    @Column(nullable = false)
    private LocalDateTime createdOn;
}
