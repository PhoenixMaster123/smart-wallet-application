package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Currency;

/** What stands in a link that somebody sends to get paid. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentLink {

    /** The username of whoever gets the money. None is longer. */
    @NotBlank
    @Size(max = 20)
    private String to;

    /** Without an amount, whoever pays chooses one. */
    @OptionalAmount
    private BigDecimal asked;

    /** The one of the amount. */
    private Currency currency;

    @Size(max = 140, message = "Use at most 140 characters")
    @Pattern(regexp = TransferRequest.ONE_LINE, message = "Write the note on one line")
    private String note;
}
