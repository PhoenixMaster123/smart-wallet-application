package app.web.dto;

import app.schedule.model.Frequency;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/** How much goes into a pocket by itself, how often and from which day on. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SavingRequest {

    @Amount
    private BigDecimal amount;

    @NotNull(message = "Choose how often")
    private Frequency frequency;

    @NotNull(message = "Choose a day")
    private LocalDate firstDay;
}
