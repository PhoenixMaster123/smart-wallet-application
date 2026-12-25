package app.exception;

import lombok.Getter;

/**
 * Something the rules of the application turn down, such as a username that is
 * taken. The message is written for the user and says what to do about it.
 */
@Getter
public class RejectedException extends RuntimeException {

    /** The form field the message belongs to. */
    private final String field;

    public RejectedException(String field, String message) {
        super(message);
        this.field = field;
    }
}
