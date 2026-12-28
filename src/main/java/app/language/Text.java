package app.language;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Something that is written now and read later, by somebody whose language is known only then.
 *
 * @param pattern in English, like for {@link Texts#of}
 * @param values  names, numbers, amounts, dates and other texts
 */
public record Text(String pattern, List<Object> values) {

    public static Text of(String pattern, Object... values) {
        return new Text(pattern, List.of(values));
    }

    /** A label in the middle of a sentence, see {@link Texts#inSentence}. */
    public static Text inSentence(String label) {
        return of(label.toLowerCase(Locale.ROOT));
    }

    /**
     * Why a payment has failed.
     *
     * @param reason       as it is stored. Some have a gap for who or what is on the other side
     * @param counterparty what belongs into that gap, or null if nobody should see it
     */
    public static Text reason(String reason, String counterparty) {
        if (reason == null) {
            return of("Failed");
        }
        return reason.contains("%s") ? of(reason, Objects.requireNonNullElse(counterparty, "…")) : of(reason);
    }
}
