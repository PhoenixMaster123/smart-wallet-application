package app.request.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** Where a request stands. Only an open one can still change. */
@Getter
@AllArgsConstructor
public enum PaymentRequestStatus {
    OPEN(null),
    PAID("This request has already been paid."),
    DECLINED("This request has already been declined."),
    CANCELLED("This request has already been cancelled.");

    /** For somebody who still wants to answer it. */
    private final String refusal;
}
