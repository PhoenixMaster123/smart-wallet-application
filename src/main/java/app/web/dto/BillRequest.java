package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Something that somebody has paid for some of a group. People are named by their id as a member of it. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BillRequest {

    @Amount
    private BigDecimal amount;

    @NotBlank(message = "Say what it was for")
    @Size(max = 60, message = "Use at most 60 characters")
    @Pattern(regexp = TransferRequest.ONE_LINE, message = "Write it on one line")
    private String description;

    private UUID paidBy;

    /** Those who take part in it. */
    private List<UUID> people;

    /** A card payment of the one who adds it, if it comes from there. */
    private UUID payment;
}
