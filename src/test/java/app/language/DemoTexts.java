package app.language;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds what the demo in docs/app says. There is no parser for JavaScript here, so this knows the few ways in which
 * its pages and modules say something.
 */
class DemoTexts {

    static final Path DEMO = Path.of("docs/app");

    private static final Pattern SCRIPT = Pattern.compile("<script type=\"module\"[^>]*>(.*?)</script>",
            Pattern.DOTALL);

    private static final Pattern CALL = Pattern.compile("\\b(t|said|refusal|count|inSentence)\\(");

    /** Where a text goes on in the next line. */
    private static final Pattern JOINT = Pattern.compile("'\\s*\\+\\s*'");

    /** Double quotes are only around texts with an apostrophe. */
    private static final Pattern QUOTED = Pattern.compile("(?<=\\b(?:t|said|refusal)\\()\"([^\"]*)\"");

    private static final char APOSTROPHE = '\u0001';

    /** {@code <dt>Paid by</dt>}, or what comes after a value. */
    private static final Pattern PIECE = Pattern.compile("(?:<[a-z][^<>]*>|})\\s*([A-Z0-9][^<>{}$`=;]*?)\\s*(?=<)");

    private static final Pattern ATTRIBUTE = Pattern.compile(
            "\\s(?:aria-label|placeholder|title|alt|data-text)=\"([^\"$]+)\"");

    /** Every text and where it was found first. */
    private final Map<String, String> texts = new TreeMap<>();

    static Map<String, String> ofTheDemo() throws IOException {

        DemoTexts found = new DemoTexts();

        try (Stream<Path> files = Files.walk(DEMO, 2)) {
            for (Path file : files.sorted().toList()) {
                String name = DEMO.relativize(file).toString();
                if (name.endsWith(".html")) {
                    SCRIPT.matcher(Files.readString(file)).results()
                            .forEach(script -> found.read(script.group(1), name));
                } else if (name.endsWith(".js") && !name.endsWith("texts.js")) {
                    found.read(Files.readString(file), name);
                }
            }
        }
        return found.texts;
    }

    private void add(String text, String place) {
        if (EnglishTexts.hasWords(text)) {
            texts.putIfAbsent(text.replace(APOSTROPHE, '\''), place);
        }
    }

    private void read(String written, String place) {

        String code = QUOTED.matcher(JOINT.matcher(written).replaceAll(""))
                .replaceAll(text -> "'" + text.group(1).replace('\'', APOSTROPHE) + "'");
        Matcher call = CALL.matcher(code);

        while (call.find()) {
            List<String> values = EnglishTexts.split(code.substring(call.end()));
            List<String> said = call.group(1).equals("count") ? values.subList(1, 3) : values.subList(0, 1);
            said.stream().flatMap(EnglishTexts::literalsIn).forEach(text -> add(text, place));
        }
        Stream.of(PIECE, ATTRIBUTE).flatMap(pattern -> pattern.matcher(code).results())
                .forEach(piece -> add(EnglishTexts.inOneLine(piece.group(1)), place));
    }
}
