package app.web.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExchangeRequest {

    @NotNull(message = "Choose a wallet")
    private UUID from;

    @NotNull(message = "Choose a wallet")
    private UUID to;

    @Amount
    private BigDecimal amount;

    /** What the page said would arrive. Nothing is exchanged for anything else. */
    private BigDecimal quoted;
}
