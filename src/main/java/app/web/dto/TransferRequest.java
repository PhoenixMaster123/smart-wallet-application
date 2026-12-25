package app.web.dto;

import jakarta.validation.constraints.NotBlank;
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
public class TransferRequest {

    @NotNull(message = "Choose a wallet")
    private UUID walletId;

    @NotBlank(message = "Enter the username of the person you are sending to")
    private String recipientUsername;

    @NotNull(message = "Enter an amount")
    @Positive(message = "Enter an amount above zero")
    private BigDecimal amount;
}
