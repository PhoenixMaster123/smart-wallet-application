package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Currency;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WalletRequest {

    @NotBlank(message = "Give the wallet a name")
    @Size(max = 30, message = "Use at most 30 characters")
    private String nickname;

    /** Only for a new wallet. Euros if nothing was chosen. */
    private Currency currency;
}
