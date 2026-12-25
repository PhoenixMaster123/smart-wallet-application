package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A bill to divide between several people. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SplitRequest {

    @Amount
    private BigDecimal amount;

    /** Their usernames, with commas or spaces between them. */
    @NotBlank(message = "Enter who pays a share")
    private String people;

    /** The one who asks pays a share as well. */
    @Builder.Default
    private boolean sharing = true;

    /** Where the money is to arrive. */
    private UUID wallet;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = TransferRequest.ONE_LINE, message = "Write the note on one line")
    private String note;

    public List<String> getNames() {
        return people == null ? List.of() : Arrays.stream(people.split("[,;\\s]+"))
                .filter(name -> !name.isEmpty())
                .distinct()
                .toList();
    }
}
