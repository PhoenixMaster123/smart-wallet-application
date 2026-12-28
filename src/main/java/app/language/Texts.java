package app.language;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * What the application says, in the language of whoever reads it. A text is known by its English words, so
 * they stay where they are used. The words in the other languages are in src/main/resources/texts.
 *
 * <p>Some English words mean two things that other languages tell apart. Then what is meant comes before a
 * bar, which is not shown: "person|Pay %s" and "Pay %s".
 *
 * <p>It is only a bean so that templates reach it, as {@code @texts}. What a page always says does not need
 * it, see {@link TextsDialect}.
 */
@Component("texts")
public final class Texts {

    private static final String FILE = "/texts/%s.json";

    private static final Map<Language, Map<String, String>> TRANSLATIONS = readAll();

    /** Only for Spring. */
    private Texts() {
    }

    private static Map<Language, Map<String, String>> readAll() {

        ObjectMapper reader = new ObjectMapper();
        Map<Language, Map<String, String>> all = new EnumMap<>(Language.class);

        for (Language language : Language.values()) {
            all.put(language, language == Language.ENGLISH
                    ? Map.of() : read(reader, FILE.formatted(language.getCode())));
        }
        return all;
    }

    private static Map<String, String> read(ObjectMapper reader, String file) {
        try (InputStream stream = Texts.class.getResourceAsStream(file)) {
            return reader.readValue(stream, new TypeReference<>() { });
        } catch (IOException e) {
            throw new UncheckedIOException("The texts in " + file + " cannot be read", e);
        }
    }

    /** @param values one for each %s or %d in the text. A percent sign is written twice if there are any */
    public static String of(String text, Object... values) {
        return in(Language.current(), text, values);
    }

    public static String in(Language language, String text, Object... values) {

        String words = TRANSLATIONS.get(language).get(text);
        if (words == null) {
            words = text.substring(text.indexOf('|') + 1);
        }
        return values.length == 0 ? words : String.format(Locale.ROOT, words, values);
    }

    /**
     * A sentence that may be none of the application, such as a name in it. Then it stays as it is.
     *
     * @return null for null
     */
    public static String translate(String sentence) {
        return sentence == null ? null : TRANSLATIONS.get(Language.current()).getOrDefault(sentence, sentence);
    }

    /** A label in the middle of a sentence: "Groceries" is "groceries" there, but "Lebensmittel" in German. */
    public static String inSentence(String label) {
        return of(label.toLowerCase(Locale.ROOT));
    }

    /** Why a payment has failed, see {@link Text#reason}. */
    public static String reason(String reason, String counterparty) {
        Text text = Text.reason(reason, counterparty);

        return of(text.pattern(), text.values().toArray());
    }

    /** The first text for one, the second for any other number, which is the first of the values in it. */
    public static String count(long number, String one, String several, Object... values) {
        return of(number == 1 ? one : several, Stream.concat(Stream.of(number), Stream.of(values)).toArray());
    }
}
