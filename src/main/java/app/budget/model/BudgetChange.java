package app.budget.model;

/** How a budget stood before a payment, and how it stands with it. */
public record BudgetChange(BudgetProgress before, BudgetProgress after) {
}
