package app.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TransactionStatus {
    SUCCEEDED("payments|Completed"),
    FAILED("payments|Failed");

    private final String label;
}
