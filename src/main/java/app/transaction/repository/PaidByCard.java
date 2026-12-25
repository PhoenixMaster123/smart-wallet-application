package app.transaction.repository;

import java.math.BigDecimal;
import java.util.UUID;

/** What the payments with one card add up to. */
public record PaidByCard(UUID card, BigDecimal total) {
}
