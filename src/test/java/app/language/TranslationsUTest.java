package app.language;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The files in src/main/resources/texts have to go with what the application says in English. The demo has copies of
 * them, with a few texts of its own.
 */
public class TranslationsUTest {

    private static final Path APPLICATION = Path.of("src/main/resources");

    private static final Path DEMO = DemoTexts.DEMO;

    private static final Pattern VALUE = Pattern.compile("%(\\d\\$)?([sd%])");

    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Z}&&[^ ]]");

    private static Path fileOf(Path side, Language language) {
        return side.resolve("texts").resolve(language.getCode() + ".json");
    }

    private static Map<String, String> read(Path side, Language language) throws IOException {
        return new ObjectMapper().readValue(fileOf(side, language).toFile(), new TypeReference<>() { });
    }

    @ParameterizedTest
    @EnumSource(value = Language.class, names = "ENGLISH", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Everything that the application says is translated, and nothing is left over from before")
    void whenTheApplicationSaysSomething_thenThereIsATranslation(Language language) throws IOException {
        Map<String, String> translated = read(APPLICATION, language);
        Map<String, String> missing = new TreeMap<>(EnglishTexts.ofTheApplication());
        Map<String, String> leftOver = new TreeMap<>(translated);

        leftOver.keySet().removeAll(missing.keySet());
        missing.keySet().removeAll(translated.keySet());

        assertThat(missing).as("Texts without a translation, and where they are").isEmpty();
        assertThat(leftOver).as("Translations of texts that nobody says").isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Language.class, names = "ENGLISH", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("The demo uses the words of the application")
    void whenBothSayTheSame_thenTheDemoHasTheSameTranslation(Language language) throws IOException {
        Map<String, String> outdated = new TreeMap<>(read(APPLICATION, language));

        outdated.entrySet().removeAll(read(DEMO, language).entrySet());

        assertThat(outdated).as("Texts to copy to docs/app/texts/%s.json", language.getCode()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Language.class, names = "ENGLISH", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Everything that the demo says is translated, too, and what only the demo says is not left over")
    void whenTheDemoSaysSomething_thenThereIsATranslation(Language language) throws IOException {
        Map<String, String> translated = read(DEMO, language);
        Map<String, String> said = DemoTexts.ofTheDemo();
        Map<String, String> missing = new TreeMap<>(said);
        Map<String, String> leftOver = new TreeMap<>(translated);

        missing.keySet().removeAll(translated.keySet());
        leftOver.keySet().removeAll(EnglishTexts.ofTheApplication().keySet());
        leftOver.keySet().removeAll(said.keySet());

        assertThat(said).hasSizeGreaterThan(900);
        assertThat(missing).as("Texts without a translation, and where they are").isEmpty();
        assertThat(leftOver).as("Translations of texts that nobody says").isEmpty();
    }

    /** Which values a text takes, in their order. */
    private static List<String> valuesIn(String text) {
        List<MatchResult> found = VALUE.matcher(text).results().toList();
        String[] kinds = new String[found.size()];
        int next = 0;
        for (MatchResult value : found) {
            int place = value.group(1) == null ? next++ : Integer.parseInt(value.group(1).substring(0, 1)) - 1;
            kinds[place] = value.group(2);
        }
        return List.of(kinds);
    }

    @ParameterizedTest
    @EnumSource(value = Language.class, names = "ENGLISH", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("A translation has a place for every value, and ends like the English text")
    void whenATextHasValues_thenSoDoesItsTranslation(Language language) throws IOException {
        // It has all those of the application as well
        assertThat(read(DEMO, language)).allSatisfy((english, translated) -> {
            assertThat(valuesIn(translated)).as(english).isEqualTo(valuesIn(english));
            assertThat(endOf(translated)).as(english).isEqualTo(endOf(english));
            assertThat(translated).isNotBlank().isEqualTo(translated.strip()).doesNotContain("|", "  ");
        });
    }

    @ParameterizedTest
    @EnumSource(value = Language.class, names = "ENGLISH", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("A space that does not break, or a hyphen that only shows where a word breaks, is written as its code")
    void whenATextHasASignThatNobodySees_thenItsFileShowsIt(Language language) throws IOException {
        assertThat(read(APPLICATION, language).values()).anyMatch(text -> INVISIBLE.matcher(text).find());
        assertThat(Files.readString(fileOf(APPLICATION, language))).doesNotContainPattern(INVISIBLE);
        assertThat(Files.readString(fileOf(DEMO, language))).doesNotContainPattern(INVISIBLE);
    }

    private static String endOf(String text) {
        return text.replaceAll("(?s).*[^.,:;?!…]", "");
    }
}
