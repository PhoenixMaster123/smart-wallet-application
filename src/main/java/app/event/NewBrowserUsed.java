package app.event;

import java.util.UUID;

/** Somebody has logged in with a browser that they had not used before. */
public record NewBrowserUsed(UUID browserId) {
}
