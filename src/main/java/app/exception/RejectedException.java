package app.exception;

import lombok.Getter;

/**
 * Something the rules of the application turn down, such as a username that is
 * taken. The message is written for the user and says what to do about it.
 */
@Getter
public class RejectedException extends RuntimeException {

    /** Real names have up to 20 characters. Of something longer, the beginning is enough to see what it was. */
    private static final int NAME_SHOWN = 30;

    /** The form field the message belongs to, or null if there is none. */
    private final String field;

    public RejectedException(String field, String message) {
        super(message);
        this.field = field;
    }

    /** For a problem that has nothing to do with what was typed. */
    public RejectedException(String message) {
        this(null, message);
    }

    /** For somebody who was here once. */
    public static RejectedException closedAccount(String field, String username) {
        return new RejectedException(field, "%s has closed their account.".formatted(username));
    }

    /** For a name that was typed into the field and that nobody has. */
    public static RejectedException unknownPerson(String field, String name) {
        String shown = name.codePointCount(0, name.length()) <= NAME_SHOWN
                ? name : name.substring(0, name.offsetByCodePoints(0, NAME_SHOWN)) + "\u2026";

        return new RejectedException(field, "Nobody here is called %s. Check the spelling.".formatted(shown));
    }
}
