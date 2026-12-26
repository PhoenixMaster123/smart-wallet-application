package app.twostep;

import app.twostep.model.AuthenticatorKey;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AuthenticatorKeyUTest {

    /** The key of the examples in RFC 6238. */
    private static final AuthenticatorKey KEY =
            new AuthenticatorKey("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @ParameterizedTest
    @CsvSource({"59, 287082", "1111111109, 081804", "1111111111, 050471", "1234567890, 005924",
            "2000000000, 279037", "20000000000, 353130"})
    @DisplayName("The codes are those of RFC 6238, so every authenticator app shows the same")
    void whenTheTimeIsFromTheStandard_thenSoIsTheCode(long seconds, String code) {
        long step = AuthenticatorKey.stepAt(Instant.ofEpochSecond(seconds));

        assertThat(KEY.codeFor(step)).isEqualTo(code);
    }

    @Test
    void whenThirtySecondsHavePassed_thenTheNextStepBegins() {
        Instant start = Instant.parse("2026-12-26T10:00:00Z");
        long step = AuthenticatorKey.stepAt(start);

        assertThat(AuthenticatorKey.stepAt(start.plusMillis(29_999))).isEqualTo(step);
        assertThat(AuthenticatorKey.stepAt(start.plusSeconds(30))).isEqualTo(step + 1);
    }

    @Test
    @DisplayName("The digits do not follow the language of the server")
    void whenTheServerWritesOtherDigits_thenTheCodeStaysTheSame() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));

            assertThat(KEY.codeFor(1)).isEqualTo("287082");
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    @DisplayName("Typed into an app, the key is Base32. Zeros at its beginning count as well")
    void whenTheKeyIsWritten_thenItIsBase32() {
        assertThat(KEY.text()).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(new AuthenticatorKey(new byte[20]).text()).isEqualTo("A".repeat(32));
    }

    @Test
    void whenKeysAreCreated_thenNoTwoAreTheSame() {
        assertThat(Stream.generate(AuthenticatorKey::create).limit(50).map(AuthenticatorKey::text))
                .doesNotHaveDuplicates()
                .allSatisfy(text -> assertThat(text).matches("[A-Z2-7]{32}"));
    }

    @Test
    @DisplayName("The link names the application and the person, whatever letters the name has")
    void whenTheKeyIsALink_thenItSaysWhoItIsFor() {
        assertThat(KEY.linkFor("Vik1234")).isEqualTo("otpauth://totp/Smart%20Wallet:Vik1234"
                + "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Smart%20Wallet");
        assertThat(KEY.linkFor("\u0418\u0432\u0430\u043D_77")).contains(":%D0%98%D0%B2%D0%B0%D0%BD_77?");
    }
}
