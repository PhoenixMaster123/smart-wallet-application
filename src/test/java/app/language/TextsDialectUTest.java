package app.language;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class TextsDialectUTest {

    private final SpringTemplateEngine pages = new SpringTemplateEngine();

    TextsDialectUTest() {
        pages.setTemplateResolver(new StringTemplateResolver());
        pages.addDialect(new TextsDialect());
    }

    @AfterEach
    void forget() {
        LocaleContextHolder.resetLocaleContext();
    }

    private String inGerman(String page, Object name) {
        LocaleContextHolder.setLocale(Locale.GERMANY);

        return pages.process(page, new Context(Locale.GERMANY, Map.of("name", name)));
    }

    @Test
    @DisplayName("What a page always says is shown in the language of its reader")
    void whenATextIsInThePage_thenItIsTranslated() {
        assertThat(inGerman("<p>Close</p>", "")).isEqualTo("<p>Schließen</p>");
        assertThat(inGerman("<p>\n    Open\n    wallet </p>", "")).isEqualTo("<p>\n    Wallet eröffnen </p>");
    }

    @Test
    @DisplayName("What nobody has translated yet stays as it is, with all its signs")
    void whenThereIsNoTranslation_thenTheTextStays() {
        String page = "<h2 title=\"Paint &amp; &quot;glue&quot;\">\n Paint &amp;\n &lt;glue&gt; </h2>";

        assertThat(inGerman(page, "")).isEqualTo(page);
    }

    @Test
    @DisplayName("So is what only some people hear or see")
    void whenATextIsInAnAttribute_thenItIsTranslated() {
        assertThat(inGerman("<input placeholder=\"Open wallet\" aria-label=\"Close\" name=\"Close\">", ""))
                .contains("placeholder=\"Wallet eröffnen\"", "aria-label=\"Schließen\"", "name=\"Close\"");
        assertThat(inGerman("<img alt=\"Open wallet\" title=\"Close\" data-text=\"Copied\" data-open=\"Close\">", ""))
                .contains("alt=\"Wallet eröffnen\"", "title=\"Schließen\"", "data-text=\"Kopiert\"",
                        "data-open=\"Close\"");
    }

    @Test
    @DisplayName("Somebody may be called like a word of the application")
    void whenAValueLooksLikeAText_thenItStaysAsItIs() {
        assertThat(inGerman("<b th:text=\"${name}\">Close</b>", "Close")).isEqualTo("<b>Close</b>");
        assertThat(inGerman("<b title=\"Close\" th:title=\"${name}\"></b>", "Close"))
                .isEqualTo("<b title=\"Close\"></b>");
    }

    @Test
    @DisplayName("The page says in which language it is, for those who have it read out")
    void whenThereIsAPage_thenItSaysItsLanguage() {
        assertThat(inGerman("<html lang=\"en\"><body lang=\"en\"></body></html>", ""))
                .isEqualTo("<html lang=\"de\"><body lang=\"en\"></body></html>");
    }

    @Test
    @DisplayName("In English everything stays as it is")
    void whenTheReaderReadsEnglish_thenNothingChanges() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        String page = "<html lang=\"en\"><p title=\"Close\"> Close &amp; open </p></html>";

        assertThat(pages.process(page, new Context(Locale.ENGLISH))).isEqualTo(page);
    }
}
