package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TransactionStatus {
    SUCCEEDED("Completed"),
    FAILED("Failed");

    private final String label;
}
