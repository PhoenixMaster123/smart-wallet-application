package app.transaction.model;

import app.user.model.User;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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
import java.util.Currency;
import java.util.UUID;

@Builder(toBuilder = true)
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class Transaction {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne
    private User owner;

    @Column(nullable = false)
    private String sender;

    @Column(nullable = false)
    private String receiver;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private BigDecimal balanceLeft;

    @Column(nullable = false)
    private Currency currency;

    /** What the amount was worth in euros at that time. Null in older transactions. */
    private BigDecimal euros;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private TransactionType type;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private TransactionStatus status;

    @Column(nullable = false)
    private String description;

    private String failureReason;

    /** Null in older transactions, see {@link TransactionCategory#of}. */
    @Enumerated(EnumType.STRING)
    // As text: a column type that lists the values would refuse every new one
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 30)
    private TransactionCategory category;

    /** What its owner has put it into instead, see {@link TransactionCategory#countedFor}. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 30)
    private TransactionCategory chosenCategory;

    /** Who the money went to or came from, if it was not the platform. */
    private String counterparty;

    @Column(length = 140)
    private String note;

    /** Null if the money has the same currency on both sides. */
    @Embedded
    private Conversion conversion;

    /** Null if it was no card payment. */
    @Embedded
    private CardUsed card;

    /** The card payment that this is the change of. Null for everything else. */
    private UUID roundUpOf;

    /**
     * The username of the one who has done it, if that was not its owner: what moves in a wallet of two people is
     * written down for both. Null for everything that its owner has done.
     */
    private String madeBy;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    /** Which wallet of its owner the money came into or left. */
    public String getWalletId() {
        return type == TransactionType.DEPOSIT ? receiver : sender;
    }

    /**
     * The same movement for the other one of two people who share the wallet. If the rest of the money is in a wallet
     * that only its owner can use, they see that it was this person, and nothing about that wallet.
     */
    public Transaction copyFor(User other) {

        boolean internal = category != null && category.isInternal();
        String person = owner.getUsername();

        return toBuilder()
                .id(null)
                .owner(other)
                .madeBy(person)
                .category(internal ? TransactionCategory.TRANSFER : category)
                .chosenCategory(null)
                .counterparty(internal ? person : counterparty)
                .conversion(conversion == null ? null : conversion.withoutFee())
                .build();
    }
}
