package app.web;

import app.card.model.Shop;
import app.language.Language;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The demo in docs/app promises to be the application's own design. It needs
 * copies of the files, because GitHub Pages serves nothing outside docs.
 */
@DisplayName("The demo in docs/app")
class DemoUTest {

    private static final Path APPLICATION = Path.of("src/main/resources/static");
    private static final Path DEMO = Path.of("docs/app");
    private static final String MANIFEST = ".webmanifest";

    private static List<Path> filesOfTheApplication() throws IOException {
        try (Stream<Path> files = Files.walk(APPLICATION)) {
            return files.filter(Files::isRegularFile).map(APPLICATION::relativize).toList();
        }
    }

    static List<Path> sharedFiles() throws IOException {
        return filesOfTheApplication().stream()
                .filter(file -> !file.toString().endsWith(".png") && !file.toString().endsWith(MANIFEST)).toList();
    }

    static List<Path> manifests() throws IOException {
        return filesOfTheApplication().stream().filter(file -> file.toString().endsWith(MANIFEST)).toList();
    }

    @ParameterizedTest
    @MethodSource("sharedFiles")
    @DisplayName("uses the stylesheets, scripts, fonts and icons of the application unchanged")
    void sharesItsFilesWithTheApplication(Path file) throws IOException {
        assertThat(DEMO.resolve(file)).exists();
        // One byte per character, so this compares fonts as well. A checkout
        // on Windows may have changed the line endings of the text files.
        assertThat(read(DEMO.resolve(file)))
                .as("Copy src/main/resources/static/%s to docs/app/%s", file, file)
                .isEqualTo(read(APPLICATION.resolve(file)));
    }

    @ParameterizedTest
    @MethodSource("manifests")
    @DisplayName("can be installed like the application, with the same icons. Only its name and addresses differ")
    void canBeInstalledToo(Path file) throws IOException {
        String manifest = read(APPLICATION.resolve(file));

        assertThat(read(DEMO.resolve(file))).isEqualTo(manifest
                .replace("\"name\": \"Smart Wallet\"", "\"name\": \"Smart Wallet demo\"")
                .replace("\"id\": \"smart-wallet\"", "\"id\": \"smart-wallet-demo\"")
                .replace("\"start_url\": \"home\"", "\"start_url\": \"index.html\"")
                .replaceAll("\"url\": \"([a-z]+)", "\"url\": \"$1.html"));
        assertThat(Pattern.compile("images/[a-z0-9-]+\\.png").matcher(manifest).results().map(MatchResult::group))
                .hasSize(6)
                .allSatisfy(icon -> assertThat(DEMO.resolve(icon)).hasSameBinaryContentAs(APPLICATION.resolve(icon)));
    }

    @Test
    @DisplayName("says on every page how it is installed")
    void leadsToItsManifest() throws IOException {
        assertThat(DEMO.resolve("images/app-180.png")).exists();
        try (Stream<Path> pages = Files.list(DEMO)) {
            assertThat(pages.filter(page -> page.toString().endsWith(".html")))
                    .allSatisfy(page -> assertThat(read(page)).contains(
                            "<link rel=\"manifest\" href=\"manifest.webmanifest\">",
                            "<link rel=\"apple-touch-icon\" href=\"images/app-180.png\">"));
        }
    }

    @Test
    @DisplayName("asks for all its files in one version, so a browser never mixes old and new ones")
    void carriesOneVersion() throws IOException {
        try (Stream<Path> files = Files.walk(DEMO)) {
            List<String> versions = files
                    .filter(file -> file.toString().endsWith(".html") || file.toString().endsWith(".js"))
                    .flatMap(file -> Pattern.compile("\\?v=[\\d.]+").matcher(read(file)).results())
                    .map(MatchResult::group)
                    .distinct()
                    .toList();

            assertThat(versions).hasSize(1);
        }
    }

    @Test
    @DisplayName("converts money with the rates of the application")
    void usesTheSameExchangeRates() throws IOException {
        Properties configured = new Properties();
        configured.load(new StringReader(read(Path.of("src/main/resources/application.properties"))));
        String prefix = "exchange.rates.";
        Map<String, String> expected = configured.stringPropertyNames().stream()
                .filter(name -> name.startsWith(prefix))
                .collect(Collectors.toMap(name -> name.substring(prefix.length()),
                        // The demo counts in whole numbers: what 100,000 euros buy
                        name -> new BigDecimal(configured.getProperty(name)).movePointRight(5)
                                .toBigIntegerExact().toString()));
        expected.put("EUR", "100000");

        String demo = read(DEMO.resolve("js/rates.js"));
        Map<String, String> used = Pattern.compile("\\b([A-Z]{3}): (\\d+)n").matcher(demo).results()
                .collect(Collectors.toMap(rate -> rate.group(1), rate -> rate.group(2)));

        assertThat(used).as("The rates in docs/app/js/rates.js").isEqualTo(expected);
        assertThat(demo).contains("RATES_DATE = '" + configured.getProperty("exchange.date"));
    }

    @Test
    @DisplayName("has the shops of the application, in the same order")
    void hasTheSameShops() throws IOException {
        String demo = read(DEMO.resolve("js/cards.js"));

        assertThat(Pattern.compile("name: '([^']+)', category: '([A-Z]+)'").matcher(demo).results()
                .map(shop -> shop.group(1) + ", " + shop.group(2)))
                .containsExactlyElementsOf(Stream.of(Shop.values())
                        .map(shop -> shop.getDisplayName() + ", " + shop.getCategory()).toList());
    }

    @Test
    @DisplayName("knows the languages of the application, and what they call themselves")
    void hasTheSameLanguages() throws IOException {
        String demo = Files.readString(DEMO.resolve("js/texts.js"));

        assertThat(Pattern.compile("(\\w+): \\{\\s+name: '([^']+)', currencyLast: (\\w+)").matcher(demo).results()
                .map(language -> language.group(1) + ", " + language.group(2) + ", " + language.group(3)))
                .containsExactlyElementsOf(Stream.of(Language.values()).map(language -> language.getCode() + ", "
                        + language.getDisplayName() + ", " + language.isCurrencyLast()).toList());
    }

    @Test
    @DisplayName("shows a page together with its content, so no empty one flashes up in between")
    void showsNoEmptyPages() throws IOException {
        Pattern waitsForItsScript = Pattern.compile("<script type=\"module\" blocking=\"render\">.*</head>",
                Pattern.DOTALL);

        try (Stream<Path> files = Files.list(DEMO)) {
            assertThat(files.filter(file -> file.toString().endsWith(".html"))
                    .filter(file -> !waitsForItsScript.matcher(read(file)).find()))
                    .as("Pages that are shown before they are drawn").isEmpty();
        }
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
