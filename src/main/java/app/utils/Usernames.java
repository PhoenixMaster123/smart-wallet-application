package app.utils;

import java.util.Arrays;
import java.util.List;

/** Several people in one field of a form. */
public final class Usernames {

    private Usernames() {
    }

    /** @param typed their names, with commas or spaces between them */
    public static List<String> of(String typed) {
        return typed == null ? List.of() : Arrays.stream(typed.split("[,;\\s]+"))
                .filter(name -> !name.isEmpty())
                .distinct()
                .toList();
    }
}
