package app.web.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Settles what somebody owes somebody else in a group. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SettleRequest {

    /** What the page has shown, in the currency of the group. Nobody settles anything else. */
    private BigDecimal amount;

    /** Where the money comes from, or where it is to arrive. Not for something that was paid in cash. */
    private UUID wallet;

    /** The day of the exchange rates on the page. */
    private LocalDate ratesDate;
}
