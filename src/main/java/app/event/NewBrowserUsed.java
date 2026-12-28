package app.event;

import app.device.model.Browser;

import java.util.UUID;

/** Somebody has logged in with a browser that they had not used before. */
public record NewBrowserUsed(UUID browserId, Browser browser) {
}
