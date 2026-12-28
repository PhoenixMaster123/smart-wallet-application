package app.language;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The languages of the application, and how they write numbers. What it says is in src/main/resources/texts. */
@Getter
@RequiredArgsConstructor
public enum Language {
    ENGLISH(Locale.ENGLISH, "English", '.', ',', 4, false),
    GERMAN(Locale.GERMAN, "Deutsch", ',', '.', 4, true),
    BULGARIAN(Locale.forLanguageTag("bg"), "Български", ',', '\u00a0', 5, true);

    private final Locale locale;

    /** What it calls itself, so that everybody finds their own. */
    private final String displayName;

    private final char decimalPoint;

    private final char thousandsSeparator;

    /** From how many digits on the thousands are set apart. */
    private final int longNumber;

    /** "12,50 €", and not "€12.50". */
    private final boolean currencyLast;

    /** "de", as in the address of its file and in the page. */
    public String getCode() {
        return locale.getLanguage();
    }

    /** The one of whoever reads the page. Without a request there is nobody, however the computer is set up. */
    public static Language current() {
        LocaleContext reader = LocaleContextHolder.getLocaleContext();

        return reader == null || reader.getLocale() == null ? ENGLISH : preferred(List.of(reader.getLocale()));
    }

    /** @param locales what a browser asks for, the best one first */
    public static Language preferred(List<Locale> locales) {
        return locales.stream().map(Language::find).flatMap(Optional::stream).findFirst().orElse(ENGLISH);
    }

    /** "1,234.50", with as many decimals as the number has. */
    public String write(BigDecimal number) {

        String[] parts = number.toPlainString().split("\\.");
        String whole = number.abs().toBigInteger().toString().length() < longNumber ? parts[0]
                : parts[0].replaceAll("(?<=\\d)(?=(\\d{3})+$)", String.valueOf(thousandsSeparator));

        return parts.length == 1 ? whole : whole + decimalPoint + parts[1];
    }

    /** "1234.50", the way it is typed into a field. Nothing sets the thousands apart there, see AmountEditor. */
    public String typed(BigDecimal number) {
        return number.toPlainString().replace('.', decimalPoint);
    }

    private static Optional<Language> find(Locale locale) {
        return Arrays.stream(values())
                .filter(language -> language.getCode().equals(locale.getLanguage())).findFirst();
    }
}
