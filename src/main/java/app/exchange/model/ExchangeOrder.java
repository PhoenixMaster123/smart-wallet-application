package app.exchange.model;

import app.user.model.User;
import app.wallet.model.Wallet;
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
import java.util.UUID;

/**
 * Money that is to be exchanged as soon as the rate is good enough. Until then it stays in its wallet, and
 * when it happens the order is deleted.
 */
@Builder
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class ExchangeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    @ManyToOne(optional = false)
    private Wallet fromWallet;

    @ManyToOne(optional = false)
    private Wallet toWallet;

    /** In the currency of the first wallet, with the fee in it. */
    @Column(nullable = false)
    private BigDecimal amount;

    /** What one unit of the first currency has to buy of the second, at least. */
    @Column(nullable = false, precision = 19, scale = RateAlert.DECIMALS)
    private BigDecimal target;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public boolean isReachedAt(BigDecimal rate) {
        return rate.compareTo(target) >= 0;
    }

    /** Whether it would do the same as the other one. */
    public boolean isLike(ExchangeOrder other) {
        return fromWallet.getId().equals(other.fromWallet.getId()) && toWallet.getId().equals(other.toWallet.getId())
                && amount.compareTo(other.amount) == 0 && target.compareTo(other.target) == 0;
    }
}
