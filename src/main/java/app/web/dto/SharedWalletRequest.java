package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Currency;

/** A new wallet for two people. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SharedWalletRequest {

    @NotBlank(message = "Give the wallet a name")
    @Size(max = 30, message = "Use at most 30 characters")
    private String nickname;

    @NotNull(message = "Choose one from the list")
    private Currency currency;

    @NotBlank(message = "Enter the username of the person you want to share it with")
    private String username;
}
