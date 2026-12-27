package app.web.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Money for a pocket of somebody else, in its currency. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContributionRequest {

    @Amount
    private BigDecimal amount;

    @NotNull(message = "Choose a wallet")
    private UUID wallet;

    /** The day of the exchange rates on the page. */
    private LocalDate ratesDate;
}
