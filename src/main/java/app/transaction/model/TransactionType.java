package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TransactionType {
    DEPOSIT("Money in"),
    WITHDRAWAL("Money out");

    private final String label;
}
