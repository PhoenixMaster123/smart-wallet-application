package app.web.view;

import org.springframework.beans.BeanUtils;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.beans.PropertyDescriptor;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A form in a dialog that was turned down: what was typed and what was wrong
 * with it. It travels over the redirect, so the page can open the dialog again.
 */
public final class RejectedForm implements Serializable {

    public static final RejectedForm NONE = new RejectedForm(null);

    /** What was typed into a field with this in its name is never sent back. */
    private static final String SECRET = "password";

    private final String dialog;

    private final HashMap<String, String> values = new HashMap<>();

    private final HashMap<String, String> errors = new HashMap<>();

    private RejectedForm(String dialog) {
        this.dialog = dialog;
    }

    /** @param dialog the id of the dialog on the page */
    public static RejectedForm of(String dialog, BindingResult form, MessageSource messages) {
        RejectedForm rejected = new RejectedForm(dialog);

        for (PropertyDescriptor property : BeanUtils.getPropertyDescriptors(form.getTarget().getClass())) {
            String field = property.getName();
            Object value = property.getWriteMethod() == null || field.toLowerCase(Locale.ROOT).contains(SECRET)
                    ? null : form.getFieldValue(field);
            if (value != null) {
                rejected.values.put(field, value.toString());
            }
        }
        for (FieldError error : form.getFieldErrors()) {
            rejected.errors.putIfAbsent(error.getField(),
                    messages.getMessage(error, LocaleContextHolder.getLocale()));
        }
        return rejected;
    }

    public boolean isFor(String dialog) {
        return dialog.equals(this.dialog);
    }

    public boolean has(String dialog, String field) {
        return isFor(dialog) && errors.containsKey(field);
    }

    public String error(String dialog, String field) {
        return isFor(dialog) ? errors.get(field) : null;
    }

    /** What was typed, or {@code initial} in a dialog that is opened for the first time. */
    public String value(String dialog, String field, String initial) {
        return isFor(dialog) ? values.get(field) : initial;
    }

    public Map<String, String> getErrors() {
        return Map.copyOf(errors);
    }
}
