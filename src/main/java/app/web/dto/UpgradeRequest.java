package app.web.dto;

import app.subscription.model.SubscriptionPeriod;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpgradeRequest {

    @NotNull(message = "Choose a billing period")
    private SubscriptionPeriod period;

    @NotNull(message = "Choose a wallet to pay from")
    private UUID walletId;

    /** The day of the exchange rates on the page. */
    private LocalDate ratesDate;
}
