package app.exception;

import app.language.Language;
import app.language.Texts;
import lombok.Getter;

/**
 * Something the rules of the application turn down, such as a username that is
 * taken. The reason is written for the user and says what to do about it, in the
 * language of whoever reads the page if it is taken from {@link #getLocalizedMessage()}.
 */
@Getter
public class RejectedException extends RuntimeException {

    /** Real names have up to 20 characters. Of something longer, the beginning is enough to see what it was. */
    private static final int NAME_SHOWN = 30;

    /** The form field the reason belongs to, or null if there is none. */
    private final String field;

    /** In English, with a gap for every value. */
    private final String reason;

    private final transient Object[] values;

    /**
     * @param field  null for a problem that has nothing to do with what was typed
     * @param reason in English, see {@link Texts#of}
     */
    public RejectedException(String field, String reason, Object... values) {
        super(Texts.in(Language.ENGLISH, reason, values));
        this.field = field;
        this.reason = reason;
        this.values = values;
    }

    /** For a problem that has nothing to do with what was typed. */
    public RejectedException(String reason) {
        this(null, reason);
    }

    @Override
    public String getLocalizedMessage() {
        return Texts.of(reason, values);
    }

    /** For somebody who was here once. */
    public static RejectedException closedAccount(String field, String username) {
        return new RejectedException(field, "%s has closed their account.", username);
    }

    /** For a name that was typed into the field and that nobody has. */
    public static RejectedException unknownPerson(String field, String name) {
        String shown = name.codePointCount(0, name.length()) <= NAME_SHOWN
                ? name : name.substring(0, name.offsetByCodePoints(0, NAME_SHOWN)) + "\u2026";

        return new RejectedException(field, "Nobody here is called %s. Check the spelling.", shown);
    }
}
