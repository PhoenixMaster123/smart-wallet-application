package app.language;

import app.exception.RejectedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

public class TextsUTest {

    @BeforeEach
    void readInGerman() {
        LocaleContextHolder.setLocale(Locale.GERMANY);
    }

    @AfterEach
    void forget() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("A text is known by its English words, and is shown in the language of whoever reads it")
    void whenThereIsATranslation_thenItIsShown() {
        assertThat(Texts.of("Open wallet")).isEqualTo("Wallet eröffnen");
        assertThat(Texts.in(Language.BULGARIAN, "Open wallet")).isEqualTo("Открий портфейл");
        assertThat(Texts.in(Language.ENGLISH, "Open wallet")).isEqualTo("Open wallet");

        LocaleContextHolder.setLocale(Locale.ENGLISH);

        assertThat(Texts.of("Open wallet")).isEqualTo("Open wallet");
    }

    @Test
    @DisplayName("Values are where the language wants them")
    void whenThereAreValues_thenTheyAreInTheText() {
        assertThat(Texts.of("Pay %s", "5,00 €")).isEqualTo("5,00 € bezahlen");
        assertThat(Texts.in(Language.ENGLISH, "Pay %s", "€5.00")).isEqualTo("Pay €5.00");
    }

    @Test
    @DisplayName("One of something is another text than several")
    void whenSomethingIsCounted_thenTheTextFitsTheNumber() {
        assertThat(Texts.count(1, "%d card", "%d cards")).isEqualTo("1 Karte");
        assertThat(Texts.count(3, "%d card", "%d cards")).isEqualTo("3 Karten");
        assertThat(Texts.count(0, "%d card", "%d cards")).isEqualTo("0 Karten");
        assertThat(Texts.count(2, "%d card with %s", "%d cards with %s", "Anna")).isEqualTo("2 cards with Anna");
    }

    @Test
    @DisplayName("A percent sign is only doubled where there are values")
    void whenThereIsAPercentSign_thenItIsShownOnce() {
        assertThat(Texts.in(Language.ENGLISH, "%s%% of %s", 80, "€5.00")).isEqualTo("80% of €5.00");
        assertThat(Texts.of("100% yours")).isEqualTo("100% yours");
    }

    @Test
    @DisplayName("What somebody has typed is no text of the application, even if it looks like one")
    void whenAValueIsAText_thenItStaysAsItIs() {
        assertThat(Texts.of("Pay %s", "Open wallet")).isEqualTo("Open wallet bezahlen");
        assertThat(Texts.of("Pay %s", "%s|%d")).isEqualTo("%s|%d bezahlen");
    }

    @Test
    @DisplayName("Words with two meanings say which one it is, but do not show it")
    void whenWordsHaveTwoMeanings_thenEachHasItsOwnTranslation() {
        assertThat(Texts.in(Language.ENGLISH, "person|Pay %s", "boris99")).isEqualTo("Pay boris99");
        assertThat(Texts.in(Language.BULGARIAN, "person|Pay %s", "boris99")).isEqualTo("Плати на boris99");
        assertThat(Texts.in(Language.BULGARIAN, "Pay %s", "5,00 €")).isEqualTo("Плати 5,00 €");
    }

    @Test
    @DisplayName("In the middle of a sentence, a label begins the way the language wants it")
    void whenALabelIsInASentence_thenItBeginsTheWayTheLanguageWantsIt() {
        assertThat(Texts.inSentence("Groceries")).isEqualTo("Lebensmittel");

        LocaleContextHolder.setLocale(Locale.ENGLISH);

        assertThat(Texts.inSentence("Groceries")).isEqualTo("groceries");
        assertThat(Text.inSentence("Groceries")).isEqualTo(Text.of("groceries"));
    }

    @Test
    @DisplayName("Why a payment has failed can have a gap for a name that not everybody is told")
    void whenAReasonHasAGap_thenItHasTheName_orShowsThatOneIsMissing() {
        String reason = "%s cannot receive money at the moment.";

        assertThat(Texts.reason(reason, "boris99")).isEqualTo("boris99 kann gerade kein Geld empfangen.");
        assertThat(Texts.reason(reason, null)).isEqualTo("… kann gerade kein Geld empfangen.");
        assertThat(Texts.reason("Card is frozen", "Corner Market")).isEqualTo("Karte ist gesperrt");
        assertThat(Texts.reason(null, "boris99")).isEqualTo("Fehlgeschlagen");
    }

    @Test
    @DisplayName("Why something is turned down stays English in the log, and only the reader gets it in their language")
    void whenSomethingIsTurnedDown_thenTheReaderAndTheLogHaveTheirOwnLanguage() {
        RejectedException rejected = RejectedException.closedAccount("username", "boris99");

        assertThat(rejected.getMessage()).isEqualTo("boris99 has closed their account.");
        assertThat(rejected.getLocalizedMessage()).isEqualTo("boris99 hat das Konto geschlossen.");

        LocaleContextHolder.setLocale(Locale.ENGLISH);

        assertThat(rejected.getLocalizedMessage()).isEqualTo("boris99 has closed their account.");
    }

    @Test
    @DisplayName("A text that nobody has translated is shown in English, which is better than nothing")
    void whenATranslationIsMissing_thenItIsEnglish() {
        assertThat(Texts.of("Paint %s green", "Garden")).isEqualTo("Paint Garden green");
        assertThat(Texts.of("wall|Paint it")).isEqualTo("Paint it");
    }
}
