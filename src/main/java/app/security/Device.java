package app.security;

import app.device.model.Browser;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One of the browsers in which somebody is logged in.
 *
 * @param id   only for the page. Whoever knows the ID of the session itself is in it
 * @param here whether it is the one that asks
 */
public record Device(UUID id, Browser browser, LocalDateTime since, LocalDateTime lastUsed, boolean here) {
}
