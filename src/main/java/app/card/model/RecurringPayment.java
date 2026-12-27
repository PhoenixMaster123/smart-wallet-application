package app.card.model;

import app.schedule.model.Frequency;
import app.transaction.model.Transaction;
import app.user.model.User;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/** A contract with a shop, like a subscription: the shop charges the card by itself, again and again. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class RecurringPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private User owner;

    @ManyToOne(optional = false)
    private Card card;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private Shop shop;

    /** In the currency of the card's wallet. */
    @Column(nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Frequency frequency;

    /** When it began. All the other dates are counted from this one. */
    @Column(nullable = false)
    private LocalDate firstDay;

    /** The date that the shop has not charged for yet. */
    @Column(nullable = false)
    private LocalDate nextDate;

    /** What became of the last date. */
    @ManyToOne
    private Transaction lastPayment;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public boolean isDue(LocalDate today) {
        return !nextDate.isAfter(today);
    }

    /**
     * Why the shop will get nothing on the next date, as far as that can be told already. Null if there is no reason.
     *
     * @param blocked the shops that the owner has blocked
     */
    public String getObstacle(Set<Shop> blocked) {
        if (blocked.contains(shop)) {
            return "Blocked";
        }
        return switch (card.getStatus()) {
            case ACTIVE -> null;
            case FROZEN -> "Card frozen";
            case USED -> "Card used";
        };
    }
}
