package app.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordRulesUTest {

    private static final String EASY = "This is easy to guess. Choose another one.";

    private static final String FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";

    @ParameterizedTest
    @ValueSource(strings = {"river-77", "correct horse battery", "  two spaces around  ", "73519042", "Pa$$ word 12",
            "\u0431\u0430\u0431\u0430 \u043C\u0435\u0446\u0430", "password for my wallet", "testament", "19870412"})
    @DisplayName("Long is enough. Nobody is told to mix letters, digits and signs")
    void whenItIsLongAndNotCommon_thenItIsGood(String password) {
        assertThat(PasswordRules.findProblem(password)).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "          "})
    void whenThereIsNothing_thenItSaysSo(String password) {
        assertThat(PasswordRules.findProblem(password)).isEqualTo("Choose a password");
    }

    @Test
    void whenItIsTooShortOrTooLong_thenItSaysHowLongItMayBe() {
        assertThat(PasswordRules.findProblem("river-7")).isEqualTo("Use at least 8 characters");
        assertThat(PasswordRules.findProblem("river-77".repeat(8))).isNull();
        assertThat(PasswordRules.findProblem("river-77".repeat(8) + "9")).isEqualTo("Use at most 64 characters");
    }

    @Test
    @DisplayName("An emoji is one character for whoever types it, not two")
    void whenItHasEmoji_thenEachCountsOnce() {
        assertThat(PasswordRules.findProblem("\uD83D\uDE00\uD83D\uDE01\uD83D\uDE02\uD83D\uDE03"))
                .isEqualTo("Use at least 8 characters");
    }

    @Test
    @DisplayName("BCrypt ignores what comes after 72 bytes, so the beginning of a longer password would open the account")
    void whenItTakesMoreBytesThanTheHashLooksAt_thenItIsRefused() {
        String cyrillic = "\u0436\u0437\u0438\u0439".repeat(9);

        assertThat(PasswordRules.findProblem(cyrillic)).isNull();
        assertThat(PasswordRules.findProblem(cyrillic + "a")).startsWith("This is too long.");
        assertThat(PasswordRules.findProblem((FAMILY + "abcd").repeat(4))).startsWith("This is too long.");

        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        String longest = "river-77".repeat(8);
        assertThat(encoder.matches(longest.substring(0, 63), encoder.encode(longest))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"aaaaaaaa", "abababab", "12312312", "11112222", "12345678", "1234567890", "87654321", "09876543",
            "abcdefgh", "hgfedcba", "qwertyui", "QWERTZUI", "poiuytre", "asdfghjk", "1q2w3e4r", "1qaz2wsx", "q1w2e3r4"})
    @DisplayName("Fingers type these by themselves, so they are the first that others try")
    void whenItIsARunOfKeys_thenItIsEasyToGuess(String password) {
        assertThat(PasswordRules.findProblem(password)).isEqualTo(EASY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "Password1!", "PASSWORT", "passwort2026", "p@ssw0rd", "P4ssword", "admin123",
            "Qwerty123", "qwertz2026!", "iloveyou", "welcome1", "letmein!", "123456abc", "smartwallet", "geheim12",
            "\u043F\u0430\u0440\u043E\u043B\u0430123"})
    @DisplayName("A word that everybody uses does not become better by a year at its end")
    void whenItIsACommonWord_thenItIsEasyToGuess(String password) {
        assertThat(PasswordRules.findProblem(password)).isEqualTo(EASY);
    }

    @ParameterizedTest
    @CsvSource({
            "viktor-2026,   viktor,  true",
            "my VIKTOR pw,  viktor,  true",
            "viktoria2026,  Viktor,  true",
            "river-77-xyz,  viktor,  false"
    })
    void whenThePasswordHasTheUsernameInIt_thenThatIsNoticed(String password, String username, boolean found) {
        assertThat(PasswordRules.containsName(password, username)).isEqualTo(found);
    }
}
