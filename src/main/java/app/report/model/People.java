package app.report.model;

/**
 * Everybody who has an account.
 *
 * @param recent how many of them are new
 */
public record People(long registered, long active, long admins, long recent) {
}
