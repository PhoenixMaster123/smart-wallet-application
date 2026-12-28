package app.web;

import app.language.Language;

import java.beans.PropertyEditorSupport;
import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Reads amounts the way people type them: "12.50" and also "12,50". Separators
 * between thousands are turned down, because "1,000" could mean either.
 */
public class AmountEditor extends PropertyEditorSupport {

    private static final Pattern AMOUNT = Pattern.compile("-?(\\d+([.,]\\d*)?|[.,]\\d+)");

    @Override
    public void setAsText(String text) {
        String amount = text.strip();

        if (amount.isEmpty()) {
            setValue(null);
            return;
        }
        if (!AMOUNT.matcher(amount).matches()) {
            throw new IllegalArgumentException("Not an amount: " + amount);
        }
        setValue(new BigDecimal(amount.replace(',', '.')));
    }

    @Override
    public String getAsText() {
        return getValue() == null ? "" : Language.current().typed((BigDecimal) getValue());
    }
}
