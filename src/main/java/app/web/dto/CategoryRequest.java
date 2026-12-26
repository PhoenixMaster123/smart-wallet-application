package app.web.dto;

import app.transaction.model.TransactionCategory;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryRequest {

    @NotNull(message = "Choose a category")
    private TransactionCategory category;

    /** For everything that goes to the same person or shop, also later. */
    private boolean all;
}
