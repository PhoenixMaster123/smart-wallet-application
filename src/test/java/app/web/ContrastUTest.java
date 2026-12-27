package app.web;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.DoubleStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Contrast the way the accessibility guidelines (WCAG 2.2) measure it, calculated from the stylesheets. */
@DisplayName("The colours of the light and the dark theme")
class ContrastUTest {

    private static final double WORDS = 4.5;
    private static final double EDGE = 1.1;

    private static final Pattern COLOUR = Pattern.compile("--([\\w-]+): (#[0-9a-f]{6});");
    private static final String MIX = "color-mix\\(in srgb, var\\(--([\\w-]+)\\), var\\(--([\\w-]+)\\) (\\d+)%\\);\\s*";

    private static List<Map<String, Color>> themes;

    @BeforeAll
    static void readTheThemes() throws IOException {
        String tokens = read("tokens.css");
        int second = tokens.indexOf("[data-theme=\"dark\"]");
        Map<String, Color> light = colours(tokens.substring(0, second));
        // What the dark theme does not mention is the same in both
        Map<String, Color> dark = new HashMap<>(light);
        dark.putAll(colours(tokens.substring(second)));
        themes = List.of(light, dark);
    }

    @ParameterizedTest(name = "{0} on {1}")
    @DisplayName("Words can be read on everything they lie on")
    @CsvSource(textBlock = """
            ink,        canvas
            ink,        surface
            ink,        inset
            ink-2,      canvas
            ink-2,      surface
            ink-2,      inset
            ink-2,      track
            iris,       canvas
            iris,       surface
            iris,       iris-soft
            iris,       iris-lift
            on-iris,    iris
            on-iris,    iris-hover
            gain,       surface
            gain,       gain-soft
            loss,       surface
            loss,       loss-soft
            warn,       warn-soft
            hero-ink,   hero
            hero-ink-2, hero
            tone-1-ink, tone-1
            tone-2-ink, tone-2
            tone-3-ink, tone-3
            tone-4-ink, tone-4
            tone-5-ink, tone-5
            tone-6-ink, tone-6
            """)
    void whenWordsLieOnAGround_thenTheyCanBeRead(String words, String ground) {
        assertThat(themes).allSatisfy(theme ->
                assertThat(contrast(theme.get(words), theme.get(ground))).isGreaterThanOrEqualTo(WORDS));
    }

    @ParameterizedTest
    @DisplayName("A button gets darker or lighter under the mouse, and its words can still be read")
    @ValueSource(strings = {"button-soft", "button-danger"})
    void whenTheMouseIsOverAButton_thenItsWordsCanStillBeRead(String button) throws IOException {
        Matcher hover = Pattern.compile("\\." + button + ":hover \\{\\s*background: " + MIX + "color: " + MIX)
                .matcher(read("base.css"));
        assertThat(hover.find()).as("The colours of .%s:hover in base.css", button).isTrue();

        assertThat(themes).allSatisfy(theme -> {
            Color ground = mix(theme.get(hover.group(1)), theme.get(hover.group(2)), hover.group(3));
            Color words = mix(theme.get(hover.group(4)), theme.get(hover.group(5)), hover.group(6));

            assertThat(contrast(words, ground)).isGreaterThanOrEqualTo(WORDS);
        });
    }

    @ParameterizedTest(name = "{0} on {1}")
    @DisplayName("Soft buttons and panels can be told from what they lie on")
    @CsvSource({"iris-soft, surface", "loss-soft, surface", "iris-lift, canvas", "surface, canvas"})
    void whenSomethingLiesOnAGround_thenItHasAnEdge(String area, String ground) {
        assertThat(themes).allSatisfy(theme ->
                assertThat(contrast(theme.get(area), theme.get(ground))).isGreaterThanOrEqualTo(EDGE));
    }

    private static String read(String stylesheet) throws IOException {
        return new ClassPathResource("static/css/" + stylesheet).getContentAsString(StandardCharsets.UTF_8);
    }

    private static Map<String, Color> colours(String styles) {
        Map<String, Color> colours = new HashMap<>();
        COLOUR.matcher(styles).results()
                .forEach(colour -> colours.put(colour.group(1), Color.decode(colour.group(2))));

        return colours;
    }

    /** What color-mix() makes of them, with this share of the second one. */
    private static Color mix(Color first, Color second, String percent) {
        float share = Integer.parseInt(percent) / 100f;
        float[] a = first.getRGBColorComponents(null);
        float[] b = second.getRGBColorComponents(null);

        return new Color(a[0] + (b[0] - a[0]) * share, a[1] + (b[1] - a[1]) * share, a[2] + (b[2] - a[2]) * share);
    }

    private static double contrast(Color one, Color other) {
        double[] sorted = DoubleStream.of(luminance(one), luminance(other)).sorted().toArray();

        return (sorted[1] + .05) / (sorted[0] + .05);
    }

    private static double luminance(Color colour) {
        return .2126 * linear(colour.getRed()) + .7152 * linear(colour.getGreen()) + .0722 * linear(colour.getBlue());
    }

    private static double linear(int channel) {
        double share = channel / 255.0;

        return share <= .04045 ? share / 12.92 : Math.pow((share + .055) / 1.055, 2.4);
    }
}
