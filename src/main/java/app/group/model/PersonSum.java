package app.group.model;

import java.math.BigDecimal;
import java.util.UUID;

/** All amounts of one person in one group. */
public record PersonSum(UUID group, UUID person, BigDecimal amount) {
}
