package app.event;

import app.exchange.model.RateAlert;

import java.math.BigDecimal;

/** An exchange rate got to where somebody wanted to be told. */
public record RateReached(RateAlert alert, BigDecimal rate) {
}
