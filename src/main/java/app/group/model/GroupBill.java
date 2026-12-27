package app.group.model;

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
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Something that one person of a group has paid for some of them. If somebody pays back what they owe, that is the
 * same: they have paid something, and only the one who gets the money has a share in it.
 */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class GroupBill {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private BillGroup group;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private BillKind kind;

    @ManyToOne(optional = false)
    private User paidBy;

    @ManyToOne(optional = false)
    private User addedBy;

    /** What it was for. Only a bill has one. */
    @Column(length = 60)
    private String description;

    /** In the currency of the group. The shares add up to it. */
    @Column(nullable = false)
    private BigDecimal amount;

    /** When it was paid, which can be before it was added. */
    @Column(nullable = false)
    private LocalDateTime paidOn;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    /** The payment of the one who has paid, if it was made with this application. */
    private UUID transactionId;
}
