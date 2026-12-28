package app.web;

import app.language.Texts;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * What is wrong with a form, in the language of whoever has sent it. The rules say it in English, and so does
 * messages.properties.
 */
@Component(AbstractApplicationContext.MESSAGE_SOURCE_BEAN_NAME)
public class FormMessages extends ResourceBundleMessageSource {

    public FormMessages() {
        setBasename("messages");
        setFallbackToSystemLocale(false);
    }

    @Override
    protected String getMessageInternal(String code, Object[] args, Locale locale) {
        return Texts.translate(super.getMessageInternal(code, args, locale));
    }

    @Override
    protected String getDefaultMessage(MessageSourceResolvable resolvable, Locale locale) {
        return Texts.translate(super.getDefaultMessage(resolvable, locale));
    }
}
