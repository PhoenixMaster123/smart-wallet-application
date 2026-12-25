package app.web.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** The wallet to pay a request from. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayRequest {

    @NotNull(message = "Choose a wallet")
    private UUID wallet;
}
