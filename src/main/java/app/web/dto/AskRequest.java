package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/** Money to ask one person for. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AskRequest {

    @NotBlank(message = "Enter the username of the person you are asking")
    private String username;

    @Amount
    private BigDecimal amount;

    /** Where it is to arrive. */
    private UUID wallet;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = TransferRequest.ONE_LINE, message = "Write the note on one line")
    private String note;
}
