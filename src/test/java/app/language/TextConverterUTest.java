package app.language;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;

/** How a text waits in the database until somebody reads it. */
public class TextConverterUTest {

    private static final Currency EURO = Currency.getInstance("EUR");

    private final TextConverter converter = new TextConverter();

    private Text storeAndRead(Text text) {
        return converter.convertToEntityAttribute(converter.convertToDatabaseColumn(text));
    }

    @Test
    @DisplayName("Every kind of value comes back as what it was, so that each language can write it in its own way")
    void whenATextIsStored_thenItComesBackAsItWas() {
        Text text = Text.of("%s: %s, %s, %d%%, %s, %s", "“Pizza” \\ \"100%s\" 🍕 Привет",
                new Money(new BigDecimal("1234.50"), EURO), LocalDate.of(2026, 12, 24), 80,
                new BigDecimal("1.0695"), Text.of("%s is frozen", "Dollars"));

        assertThat(storeAndRead(text)).isEqualTo(text);
        assertThat(storeAndRead(Text.of("Pay it"))).isEqualTo(Text.of("Pay it"));
    }

    @Test
    void whenThereIsNoText_thenNothingIsStored() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }

    @Test
    @DisplayName("Whatever is neither a number nor a text is written the way it writes itself")
    void whenAValueIsSomethingElse_thenItIsStoredAsText() {
        assertThat(storeAndRead(Text.of("1 %s", EURO))).isEqualTo(Text.of("1 %s", "EUR"));
    }

    @Test
    @DisplayName("The longest names and notes fit, even if every sign of them takes six in the database")
    void whenEverythingIsAsLongAsPossible_thenItFits() {
        Text text = Text.of("From %s. “%s”", "\"".repeat(30), "\u0001".repeat(140));

        assertThat(converter.convertToDatabaseColumn(text)).hasSizeBetween(900, TextConverter.LONGEST);
        assertThat(storeAndRead(text)).isEqualTo(text);
    }
}
