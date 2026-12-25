package app.schedule.model;

import app.transaction.model.TransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

/**
 * A scheduled transfer the way its owner sees it.
 *
 * @param nextDate null if it was made once and is done
 * @param paymentId the last payment, or null if there was none yet
 * @param failureReason why the last payment failed
 */
public record ScheduleEntry(UUID id, String recipient, BigDecimal amount, Currency currency, String note,
                            Frequency frequency, LocalDate nextDate, boolean paused, UUID paymentId,
                            TransactionStatus paymentStatus, LocalDateTime paidOn, String failureReason) {

    public boolean isRepeating() {
        return frequency != Frequency.ONCE;
    }

    /** Whether the last payment did not go through. */
    public boolean isFailed() {
        return paymentStatus == TransactionStatus.FAILED;
    }
}
