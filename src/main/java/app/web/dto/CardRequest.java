package app.web.dto;

import app.card.model.CardColour;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CardRequest {

    @NotBlank(message = "Give the card a name")
    @Size(max = 30, message = "Use at most 30 characters")
    private String name;

    @NotNull(message = "Choose a wallet")
    private UUID wallet;

    @NotNull(message = "Choose a colour")
    private CardColour colour;

    private boolean singleUse;
}
