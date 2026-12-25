package app.request.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** Where a request stands. Only an open one can still change. */
@Getter
@AllArgsConstructor
public enum PaymentRequestStatus {
    OPEN("open"),
    PAID("paid"),
    DECLINED("declined"),
    CANCELLED("cancelled");

    private final String word;
}
