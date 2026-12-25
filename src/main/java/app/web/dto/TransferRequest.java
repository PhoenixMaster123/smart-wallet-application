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

    /** No line breaks and no other control characters. */
    static final String ONE_LINE = "[^\\p{Cc}\\p{Zl}\\p{Zp}]*";

    @NotNull(message = "Choose a wallet")
    private UUID walletId;

    @NotBlank(message = "Enter the username of the person you are sending to")
    private String recipientUsername;

    @Amount
    private BigDecimal amount;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = ONE_LINE, message = "Write the note on one line")
    private String note;
}
