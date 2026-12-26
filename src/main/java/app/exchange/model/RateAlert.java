package app.exchange.model;

import app.user.model.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

/** Somebody wants to know when a rate gets somewhere. It is deleted when they are told. */
@Builder
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class RateAlert {

    /** With more decimals than anybody needs, as one krona is only 0.08898 euros. */
    public static final int DECIMALS = 6;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    /** One unit of this one ... */
    @Column(nullable = false)
    private Currency fromCurrency;

    /** ... buys so much of that one. */
    @Column(nullable = false)
    private Currency toCurrency;

    @Column(nullable = false, precision = 19, scale = DECIMALS)
    private BigDecimal target;

    /** Whether the rate was lower when the alert was set, so that it has to rise. */
    @Column(nullable = false)
    private boolean rising;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public boolean isReachedAt(BigDecimal rate) {
        return rising ? rate.compareTo(target) >= 0 : rate.compareTo(target) <= 0;
    }

    /** Whether it is about the same as the other one. */
    public boolean isLike(RateAlert other) {
        return fromCurrency.equals(other.fromCurrency) && toCurrency.equals(other.toCurrency)
                && target.compareTo(other.target) == 0 && rising == other.rising;
    }
}
