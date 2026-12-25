package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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

    @Amount
    private BigDecimal amount;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]*", message = "Write the note on one line")
    private String note;
}
