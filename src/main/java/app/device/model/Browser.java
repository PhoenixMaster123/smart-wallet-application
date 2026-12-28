package app.device.model;

import app.language.Text;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.util.Map.entry;

/** A browser and what it runs on, in the words that people use for them. */
public record Browser(String name, String system, boolean phone) {

    /** Nearly every browser claims to be some of the others as well, so the first one that fits counts. */
    private static final List<Map.Entry<String, String>> NAMES = List.of(
            entry("Edg", "Edge"),
            entry("OPR/", "Opera"),
            entry("SamsungBrowser/", "Samsung Internet"),
            entry("Firefox/", "Firefox"),
            entry("FxiOS/", "Firefox"),
            entry("Chrome/", "Chrome"),
            entry("CriOS/", "Chrome"),
            entry("Safari/", "Safari"));

    private static final List<Map.Entry<String, String>> SYSTEMS = List.of(
            entry("iPhone", "iPhone"),
            entry("iPad", "iPad"),
            entry("Android", "Android"),
            entry("Windows", "Windows"),
            entry("CrOS", "ChromeOS"),
            entry("Macintosh", "Mac"),
            entry("Linux", "Linux"));

    /** @param userAgent what a browser says about itself. It can be missing or anything else */
    public static Browser of(String userAgent) {
        String text = Objects.toString(userAgent, "");

        return new Browser(find(NAMES, text), find(SYSTEMS, text), text.contains("Mobile"));
    }

    private static String find(List<Map.Entry<String, String>> words, String text) {
        return words.stream()
                .filter(word -> text.contains(word.getKey()))
                .map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }

    /** A symbol in images/icons.svg. */
    public String icon() {
        return phone ? "smartphone" : "laptop";
    }

    /** "Chrome on Windows", for whoever reads it. */
    public Text getLabel() {
        Text browser = name == null ? Text.of("Unknown browser") : Text.of("%s", name);

        return system == null ? browser : Text.of("browser|%s on %s", browser, system);
    }

    /** The same in English. */
    @Override
    public String toString() {
        return Objects.requireNonNullElse(name, "Unknown browser") + (system == null ? "" : " on " + system);
    }
}
