package app.group.model;

import java.math.BigDecimal;
import java.util.UUID;

/** What somebody bears of a bill. */
public record ShareEntry(UUID bill, UUID person, String username, BigDecimal amount) {
}
