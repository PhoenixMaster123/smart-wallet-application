package app.pocket.model;

import app.user.model.User;
import app.wallet.model.Wallet;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/** Money put aside from a wallet. It has the currency of that wallet and goes back there. */
@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
public class Pocket {

    /** How many times the change of a card payment can go in. */
    public static final List<Integer> ROUND_UP_TIMES = List.of(1, 2, 3, 5, 10);

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false)
    private User owner;

    @ManyToOne(optional = false)
    private Wallet wallet;

    @Column(nullable = false, length = 30)
    private String name;

    @Column(nullable = false)
    private BigDecimal balance;

    /** What its owner has taken out since others save in it as well. Null if it was nothing yet. */
    private BigDecimal takenOut;

    /** What the change of card payments has brought so far. Null if it was nothing yet. */
    private BigDecimal roundedUp;

    /** How many times the change goes in. Null means once. */
    private Integer roundUpTimes;

    /** How much there should be one day, or null. */
    private BigDecimal targetAmount;

    /** When it should be there, or null. */
    private LocalDate targetDate;

    /** What goes in by itself, or null. It ends when the target is reached. */
    @Embedded
    private SavingPlan saving;

    @Column(nullable = false)
    private LocalDateTime createdOn;

    public BigDecimal getTakenOut() {
        return takenOut == null ? BigDecimal.ZERO : takenOut;
    }

    public int getRoundUpTimes() {
        return roundUpTimes == null ? 1 : roundUpTimes;
    }

    /** What goes in when a card pays this price: nothing if it is a whole amount. */
    public BigDecimal getRoundUpOf(BigDecimal price) {
        return price.setScale(0, RoundingMode.CEILING).subtract(price).multiply(BigDecimal.valueOf(getRoundUpTimes()));
    }

    /** Puts the change of a card payment in. */
    public void collect(BigDecimal change) {
        balance = balance.add(change);
        roundedUp = roundedUp == null ? change : roundedUp.add(change);
    }

    /** Whether card payments from its wallet are rounded up into it. */
    public boolean isCollecting() {
        return id != null && id.equals(wallet.getRoundUpsInto());
    }

    public boolean hasMoney() {
        return balance.signum() > 0;
    }

    /** What is still missing to the target. */
    public BigDecimal getMissing() {
        return targetAmount == null ? BigDecimal.ZERO : targetAmount.subtract(balance).max(BigDecimal.ZERO);
    }

    public boolean isReached() {
        return targetAmount != null && getMissing().signum() == 0;
    }

    /** How much of the target is there. Rounded down, so 100 means that nothing is missing. */
    public int getPercent() {
        return targetAmount == null ? 0 : balance.min(targetAmount).multiply(HUNDRED)
                .divide(targetAmount, 0, RoundingMode.DOWN).intValue();
    }

    /** How much goes in on the next date: never more than what is missing to the target. */
    public BigDecimal getNextSaving() {
        return targetAmount == null ? saving.amount() : saving.amount().min(getMissing());
    }

    /** When there is enough at this pace. Null if nothing goes in by itself, or if it is later than the latest day. */
    public LocalDate getReachedOn(LocalDate latest) {
        return targetAmount == null || saving == null || saving.isPaused() ? null : saving.dateOf(getMissing(), latest);
    }

    /** What to put aside in each month that is left. Null within the last month and if nothing is missing. */
    public BigDecimal getNeededPerMonth(LocalDate today) {
        long months = targetDate == null ? 0 : ChronoUnit.MONTHS.between(today, targetDate);

        return months < 1 || getMissing().signum() == 0
                ? null : getMissing().divide(BigDecimal.valueOf(months), 2, RoundingMode.UP);
    }
}
