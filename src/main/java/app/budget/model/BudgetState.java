package app.budget.model;

/** Whether it is time to be careful. */
public enum BudgetState {
    FINE,
    /** Most of it is used, but not all. */
    CLOSE,
    USED_UP,
    EXCEEDED
}
