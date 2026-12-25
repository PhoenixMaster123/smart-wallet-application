package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A new pocket, or the changes to one. The wallet of a pocket cannot be changed. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PocketRequest {

    @NotBlank(message = "Give the pocket a name")
    @Size(max = 30, message = "Use at most 30 characters")
    private String name;

    private UUID wallet;

    @OptionalAmount
    private BigDecimal targetAmount;

    private LocalDate targetDate;
}
