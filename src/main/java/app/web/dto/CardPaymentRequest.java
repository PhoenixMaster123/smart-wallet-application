package app.web.dto;

import app.card.model.Shop;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CardPaymentRequest {

    @NotNull(message = "Choose a shop")
    private Shop shop;

    @Amount
    private BigDecimal amount;
}
