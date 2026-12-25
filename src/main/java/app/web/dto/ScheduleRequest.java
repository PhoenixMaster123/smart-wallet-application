package app.web.dto;

import app.schedule.model.Frequency;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A transfer to make later. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScheduleRequest {

    @NotBlank(message = "Enter the username of the person you are sending to")
    private String username;

    @Amount
    private BigDecimal amount;

    @NotNull(message = "Choose a wallet")
    private UUID wallet;

    @NotNull(message = "Choose how often")
    private Frequency frequency;

    @NotNull(message = "Choose a day")
    private LocalDate firstDay;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = TransferRequest.ONE_LINE, message = "Write the note on one line")
    private String note;
}
