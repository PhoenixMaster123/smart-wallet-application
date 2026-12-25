package app.notification.model;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/** Something that somebody should know about, in the words that were right when it happened. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    // As text, because MySQL would not accept a new constant in a column of its own enum type
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private NotificationKind kind;

    @Column(nullable = false)
    private String title;

    private String detail;

    /** The page of the application that has more about it. */
    @Column(nullable = false)
    private String link;

    /** When it happened. */
    @Column(nullable = false)
    private LocalDateTime createdOn;

    /** Null until its owner has seen it. */
    private LocalDateTime readOn;

    public boolean isUnread() {
        return readOn == null;
    }
}
