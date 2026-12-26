package app.web.view;

import app.exchange.model.RateAlert;

import java.math.BigDecimal;

/** An alert, and where its rate is now. */
public record WatchedRate(RateAlert alert, BigDecimal now) {
}
