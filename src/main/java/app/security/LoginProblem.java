package app.security;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/** Why a login did not work or is over, and what the page says about it. */
@Getter
@AllArgsConstructor
public enum LoginProblem {
    WRONG_PASSWORD("/login?error", "Wrong username or password. Check both and try again."),
    WRONG_CODE("/login/code?error", "That code did not work. Each one works once, so use the next one your app shows."),
    TOO_MANY_ATTEMPTS("/login?wait", "Too many wrong attempts. Wait 15 minutes, then try again."),
    DEACTIVATED("/login?deactivated", "This account is deactivated. Ask an administrator to activate it again."),
    TOO_LATE("/login?late", "That took too long. Log in again."),
    ENDED("/login?ended", "You were logged out from another browser, or your account was changed. Log in again."),
    OUTDATED("/login?outdated", "That page was open for too long, or your browser blocks cookies. Log in again."),
    OUTDATED_REGISTRATION("/register?outdated",
            "That page was open for too long, or your browser blocks cookies. Fill it in again.");

    /** Where the browser goes on. The page finds the problem again by the end of its address. */
    private final String page;

    private final String message;

    /** @param parameters the names of those in the address of the page */
    public static Optional<LoginProblem> at(String path, Set<String> parameters) {
        return Arrays.stream(values())
                .filter(problem -> parameters.stream().anyMatch(name -> problem.page.equals(path + "?" + name)))
                .findFirst();
    }
}
