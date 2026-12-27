package app.web.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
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
public class ExchangeOrderRequest {

    /** The wallets that are chosen on the page. */
    private UUID from;

    private UUID to;

    @Amount
    private BigDecimal amount;

    @NotNull(message = "Enter a rate")
    @Positive(message = "Enter a rate above zero")
    @Digits(integer = 6, fraction = 6, message = "Enter a rate like 1.0695, with at most six decimals")
    private BigDecimal rate;
}
