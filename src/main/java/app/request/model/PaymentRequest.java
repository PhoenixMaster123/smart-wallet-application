package app.request.model;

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

/** Money that one user asks another one for. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class PaymentRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Who asks, and gets the money. */
    @ManyToOne(optional = false)
    private User requester;

    /** Who is asked. Nobody else can pay or decline. */
    @ManyToOne(optional = false)
    private User payer;

    /** Where the money is to arrive. The amount is in its currency. */
    @ManyToOne(optional = false)
    private Wallet wallet;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(length = 140)
    private String note;

    // As text, because MySQL would not accept a new constant in a column of its own enum type
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private PaymentRequestStatus status;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    /** When it was paid, declined or cancelled. */
    private LocalDateTime answeredOn;
}
