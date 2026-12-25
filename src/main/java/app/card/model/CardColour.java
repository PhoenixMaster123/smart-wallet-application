package app.card.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** What a card looks like. The colours are in components.css, as .paycard-indigo and so on. */
@Getter
@AllArgsConstructor
public enum CardColour {
    INDIGO("Indigo"),
    IRIS("Iris"),
    PINE("Pine"),
    BERRY("Berry"),
    OCEAN("Ocean"),
    GRAPHITE("Graphite");

    private final String label;
}
