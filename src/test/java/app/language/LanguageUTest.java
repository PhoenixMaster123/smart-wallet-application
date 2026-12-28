package app.language;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

public class LanguageUTest {

    @AfterEach
    void forget() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("A browser says which languages somebody reads, the best one first. The first that is there is used")
    void whenABrowserAsksForSeveral_thenTheFirstOneThatIsThereIsUsed() {
        assertThat(Language.preferred(List.of(Locale.FRENCH, Locale.forLanguageTag("de-AT"), Locale.ENGLISH)))
                .isEqualTo(Language.GERMAN);
        assertThat(Language.preferred(List.of(Locale.forLanguageTag("bg-BG")))).isEqualTo(Language.BULGARIAN);
        assertThat(Language.preferred(List.of(Locale.US, Locale.GERMANY))).isEqualTo(Language.ENGLISH);
    }

    @Test
    @DisplayName("Whoever reads none of them gets English")
    void whenThereIsNoneOfThem_thenItIsEnglish() {
        assertThat(Language.preferred(List.of(Locale.JAPANESE, Locale.FRENCH))).isEqualTo(Language.ENGLISH);
        assertThat(Language.preferred(List.of())).isEqualTo(Language.ENGLISH);
    }

    @Test
    @DisplayName("Without a request there is no reader, whatever the computer is set to")
    void whenNobodyReads_thenItIsEnglish() {
        Locale computer = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);

            assertThat(Language.current()).isEqualTo(Language.ENGLISH);
        } finally {
            Locale.setDefault(computer);
        }

        LocaleContextHolder.setLocale(Locale.GERMANY);

        assertThat(Language.current()).isEqualTo(Language.GERMAN);
    }
}
