package app.web.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/** The wallet to pay a request from. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayRequest {

    @NotNull(message = "Choose a wallet")
    private UUID wallet;

    /** The day of the exchange rates on the page. */
    private LocalDate ratesDate;
}
