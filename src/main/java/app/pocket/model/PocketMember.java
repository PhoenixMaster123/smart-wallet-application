package app.pocket.model;

import app.user.model.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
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

/** Somebody who saves in a pocket of somebody else, or is invited to. The amounts have the currency of the pocket. */
@Builder(toBuilder = true)
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"pocket_id", "person_id"}))
public class PocketMember {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private Pocket pocket;

    @ManyToOne(optional = false)
    private User person;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private MemberStatus status;

    /** What they have put in, without what they got back. */
    @Column(nullable = false)
    private BigDecimal added;

    /** How much of that is still in it. They get it back when the pocket is closed. */
    @Column(nullable = false)
    private BigDecimal remaining;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public boolean isInvited() {
        return status == MemberStatus.INVITED;
    }

    public boolean isJoined() {
        return status == MemberStatus.JOINED;
    }

    public boolean isGone() {
        return status == MemberStatus.LEFT;
    }

    public boolean hasMoney() {
        return remaining.signum() > 0;
    }

    /** Whether the owner has taken out some of theirs. */
    public boolean isUsed() {
        return remaining.compareTo(added) < 0;
    }

    public void add(BigDecimal amount) {
        added = added.add(amount);
        remaining = remaining.add(amount);
    }

    /** What is still there leaves the pocket with them. */
    public void takeBack() {
        added = added.subtract(remaining);
        remaining = BigDecimal.ZERO;
    }
}
