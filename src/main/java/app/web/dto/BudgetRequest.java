package app.web.dto;

import app.transaction.model.TransactionCategory;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** What somebody wants to spend at most in a month. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BudgetRequest {

    /** Null for everything. */
    private TransactionCategory category;

    @Amount
    private BigDecimal amount;
}
