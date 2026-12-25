package app.schedule.model;

import app.transaction.model.Transaction;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A transfer that is made later, once or again and again. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class ScheduledTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private User owner;

    /** Where the money comes from. */
    @ManyToOne(optional = false)
    private Wallet wallet;

    @ManyToOne(optional = false)
    private User recipient;

    /** In the currency of the wallet. */
    @Column(nullable = false)
    private BigDecimal amount;

    @Column(length = 140)
    private String note;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Frequency frequency;

    /** All the other dates are counted from this one. */
    @Column(nullable = false)
    private LocalDate firstDay;

    /** The date that has not been paid yet, or null if there is none left. */
    private LocalDate nextDate;

    @Column(nullable = false)
    private boolean paused;

    /** What became of the last date. */
    @ManyToOne
    private Transaction lastPayment;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public boolean isRepeating() {
        return frequency != Frequency.ONCE;
    }

    public boolean isDue(LocalDate today) {
        return !paused && nextDate != null && !nextDate.isAfter(today);
    }
}
