package app.language;

import org.springframework.stereotype.Component;
import org.thymeleaf.context.ITemplateContext;
import org.thymeleaf.dialect.AbstractProcessorDialect;
import org.thymeleaf.engine.AttributeName;
import org.thymeleaf.model.IProcessableElementTag;
import org.thymeleaf.model.IText;
import org.thymeleaf.processor.IProcessor;
import org.thymeleaf.processor.element.AbstractAttributeTagProcessor;
import org.thymeleaf.processor.element.IElementTagStructureHandler;
import org.thymeleaf.processor.text.AbstractTextProcessor;
import org.thymeleaf.processor.text.ITextStructureHandler;
import org.thymeleaf.templatemode.TemplateMode;
import org.unbescape.html.HtmlEscape;

import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Translates what a template always says: the text between its tags, and in the attributes that people read.
 * What a template puts there itself, such as a name, is left alone, because that could look like such a text.
 */
@Component
public class TextsDialect extends AbstractProcessorDialect {

    /** Before those of Thymeleaf, so that a value from th:title is not taken for a text of the page. */
    private static final int FIRST = 1;

    public TextsDialect() {
        super("Texts", null, FIRST);
    }

    @Override
    public Set<IProcessor> getProcessors(String dialectPrefix) {
        return Set.of(new FixedText(),
                new FixedAttribute(null, "aria-label", TextsDialect::translate),
                new FixedAttribute(null, "placeholder", TextsDialect::translate),
                new FixedAttribute(null, "title", TextsDialect::translate),
                new FixedAttribute(null, "alt", TextsDialect::translate),
                // What a script shows later, see js/app.js
                new FixedAttribute(null, "data-text", TextsDialect::translate),
                new FixedAttribute("html", "lang", english -> Language.current().getCode()));
    }

    /** Line breaks are only there to keep the lines of the template short. */
    private static String inOneLine(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    private static String translate(String text) {
        return Texts.translate(inOneLine(text));
    }

    private static final class FixedText extends AbstractTextProcessor {

        private FixedText() {
            super(TemplateMode.HTML, FIRST);
        }

        @Override
        protected void doProcess(ITemplateContext context, IText text, ITextStructureHandler structure) {

            String original = text.getText();
            if (Language.current() == Language.ENGLISH || original.isBlank()) {
                return;
            }

            String english = inOneLine(HtmlEscape.unescapeHtml(original));
            String translated = Texts.translate(english);

            if (!translated.equals(english)) {
                String indent = original.substring(0, original.length() - original.stripLeading().length());
                String end = original.substring(original.stripTrailing().length());
                structure.setText(indent + HtmlEscape.escapeHtml4Xml(translated) + end);
            }
        }
    }

    private static final class FixedAttribute extends AbstractAttributeTagProcessor {

        private final UnaryOperator<String> translation;

        private FixedAttribute(String element, String attribute, UnaryOperator<String> translation) {
            super(TemplateMode.HTML, null, element, false, attribute, false, FIRST, false);
            this.translation = translation;
        }

        @Override
        protected void doProcess(ITemplateContext context, IProcessableElementTag tag, AttributeName name,
                                 String value, IElementTagStructureHandler structure) {
            if (Language.current() != Language.ENGLISH) {
                structure.setAttribute(name.getAttributeName(), HtmlEscape.escapeHtml4Xml(translation.apply(value)));
            }
        }
    }
}
