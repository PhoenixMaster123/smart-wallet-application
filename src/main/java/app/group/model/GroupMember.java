package app.group.model;

import app.user.model.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import java.time.LocalDateTime;
import java.util.UUID;

/** Somebody who is in a group, or invited to it. Whoever leaves is no member any more. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"group_id", "person_id"}))
public class GroupMember {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private BillGroup group;

    @ManyToOne(optional = false)
    private User person;

    @ManyToOne(optional = false)
    private User invitedBy;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    /** Null as long as they have not accepted. Until then they see nothing and cannot owe anything. */
    private LocalDateTime joinedOn;

    public boolean isJoined() {
        return joinedOn != null;
    }
}
