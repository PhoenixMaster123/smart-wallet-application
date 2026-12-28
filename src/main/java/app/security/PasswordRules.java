package app.security;

import app.language.Texts;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a new password has to be like: long, and not one of the first that others
 * would try. It need not mix letters, digits and signs. That makes passwords hard
 * to remember, and people end up with "Password1!" anyway.
 */
public final class PasswordRules {

    private static final int SHORTEST = 8;

    private static final int LONGEST = 64;

    /** BCrypt ignores whatever comes after that, so a part of a longer password would be enough to log in. */
    private static final int MOST_BYTES = 72;

    private static final int FEWEST_DIFFERENT_SIGNS = 4;

    /** What fingers type by themselves, also backwards. */
    private static final List<String> RUNS = List.of("01234567890123456789", "abcdefghijklmnopqrstuvwxyz",
            "qwertyuiop", "qwertzuiop", "asdfghjkl", "1qaz2wsx3edc4rfv", "1q2w3e4r5t6y7u8i9o0p", "q1w2e3r4t5y6u7i8");

    /** What the most common passwords are made of, once digits and signs around it are taken away. */
    private static final Set<String> COMMON_WORDS = Set.of("abc", "abcd", "abcde", "abcdef", "admin", "asdf",
            "asdfgh", "baseball", "changeme", "computer", "dragon", "football", "geheim", "hallo", "hello",
            "iloveyou", "internet", "letmein", "login", "master", "money", "monkey", "parola", "pass", "passwort",
            "password", "princess", "qwer", "qwert", "qwerty", "qwertz", "secret", "shadow", "smartwallet",
            "starwars", "sunshine", "superman", "test", "trustno", "user", "wallet", "welcome", "whatever",
            "\u043F\u0430\u0440\u043E\u043B\u0430");

    private PasswordRules() {
    }

    /** What is wrong with a password that somebody wants to have, or null if it is a good one. */
    public static String findProblem(String password) {

        if (password == null || password.isBlank()) {
            return Texts.of("Choose a password");
        }

        int length = password.codePointCount(0, password.length());
        if (length < SHORTEST) {
            return Texts.of("Use at least %d characters", SHORTEST);
        }
        if (length > LONGEST) {
            return Texts.of("Use at most %d characters", LONGEST);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MOST_BYTES) {
            return Texts.of("This is too long. Emoji and letters like \u0436 or \u00E9 take more room than others.");
        }

        return isEasyToGuess(password.toLowerCase(Locale.ROOT))
                ? Texts.of("This is easy to guess. Choose another one.") : null;
    }

    /** Whoever tries to get in begins with the name on the account. */
    public static boolean containsName(String password, String username) {
        return password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT));
    }

    private static boolean isEasyToGuess(String password) {

        String backwards = new StringBuilder(password).reverse().toString();

        return password.codePoints().distinct().count() < FEWEST_DIFFERENT_SIGNS
                || RUNS.stream().anyMatch(run -> run.contains(password) || run.contains(backwards))
                || COMMON_WORDS.contains(findWord(password));
    }

    /** "p@ssw0rd1!" is still "password". */
    private static String findWord(String password) {
        return password.replaceAll("^[^\\p{L}]+|[^\\p{L}]+$", "")
                .replace('@', 'a').replace('4', 'a').replace('0', 'o').replace('1', 'l').replace('3', 'e')
                .replace('$', 's').replace('5', 's');
    }
}
