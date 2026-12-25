package app.web.view;

import lombok.Value;

import java.util.Map;

/** One of the menus over the activity feed. */
@Value
public class FilterMenu {

    /** The part of the address it changes. */
    String part;

    /** What it says while it does not limit anything. */
    String any;

    Object current;

    Map<Object, String> options;

    public String getLabel() {
        return options.getOrDefault(current, any);
    }
}
