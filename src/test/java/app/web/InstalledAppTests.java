package app.web;

import app.user.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpSession;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a browser needs to put the application among the apps of a device. It asks for that without a login. */
public class InstalledAppTests extends LoginPages {

    private static final Pattern MANIFEST = Pattern.compile("<link rel=\"manifest\" href=\"([^\"]+)\">");

    private static final Pattern APPLE_ICON = Pattern.compile("<link rel=\"apple-touch-icon\" href=\"([^\"]+)\">");

    private final MockHttpSession session = new MockHttpSession();

    private User anna;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
    }

    private static String only(Pattern pattern, String html) {
        List<String> found = pattern.matcher(html).results().map((MatchResult match) -> match.group(1)).toList();

        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private JsonNode manifest(String language) throws Exception {
        String html = mockMvc.perform(get("/login").header("Accept-Language", language))
                .andReturn().getResponse().getContentAsString();
        byte[] manifest = mockMvc.perform(get(only(MANIFEST, html))).andExpect(status().isOk())
                .andExpect(content().contentType("application/manifest+json"))
                .andReturn().getResponse().getContentAsByteArray();

        return new ObjectMapper().readTree(manifest);
    }

    private BufferedImage picture(String address) throws Exception {
        byte[] picture = mockMvc.perform(get(address)).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray();

        return ImageIO.read(new ByteArrayInputStream(picture));
    }

    private void assertAllIconsAreThere(JsonNode icons) throws Exception {
        assertThat(icons).isNotEmpty();
        for (JsonNode icon : icons) {
            BufferedImage picture = picture("/" + icon.path("src").asText());

            assertThat(picture.getWidth() + "x" + picture.getHeight()).isEqualTo(icon.path("sizes").asText());
        }
    }

    @Test
    @DisplayName("The manifest has a name, a start and icons in the sizes that Android and Chrome ask for")
    void whenABrowserAsks_thenItGetsAllItNeedsToInstallIt() throws Exception {
        JsonNode manifest = manifest("en");

        assertThat(manifest.path("name").asText()).isEqualTo("Smart Wallet");
        assertThat(manifest.path("display").asText()).isEqualTo("standalone");
        assertThat(manifest.path("start_url").asText()).isEqualTo("home");
        assertThat(manifest.path("icons").findValuesAsText("sizes")).contains("192x192", "512x512");
        assertThat(manifest.path("icons").findValuesAsText("purpose")).contains("maskable");
        assertAllIconsAreThere(manifest.path("icons"));
    }

    @ParameterizedTest
    @DisplayName("Only its words are in the language of the page that it is installed from")
    @CsvSource({"de, Geld senden", "bg, Изпрати пари"})
    void whenThePageIsInAnotherLanguage_thenTheManifestIsToo(String language, String sendMoney) throws Exception {
        JsonNode manifest = manifest(language);

        assertThat(manifest.path("lang").asText()).isEqualTo(language);
        assertThat(manifest.path("shortcuts").findValuesAsText("name")).hasSize(3).contains(sendMoney);
        assertThat(manifest.path("description")).isNotEqualTo(manifest("en").path("description"));
        assertThat(withoutWords(manifest)).isEqualTo(withoutWords(manifest("en")));
    }

    private static JsonNode withoutWords(JsonNode manifest) {
        ObjectNode rest = manifest.deepCopy();
        rest.remove(List.of("lang", "description"));
        rest.path("shortcuts").forEach(shortcut -> ((ObjectNode) shortcut).remove("name"));

        return rest;
    }

    @Test
    @DisplayName("Its address follows its content, so a changed one is noticed although browsers keep it for a year")
    void whenTheManifestChanges_thenItsAddressDoesToo() throws Exception {
        assertThat(only(MANIFEST, page("/login", session))).matches("/manifest-[0-9a-f]{32}\\.webmanifest");
    }

    @Test
    @DisplayName("Without corners that can be seen through: an iPhone would fill them with black")
    void whenAnIPhoneAsksForTheIcon_thenItIsAFullSquare() throws Exception {
        BufferedImage icon = picture(only(APPLE_ICON, page("/login", session)));

        assertThat(icon.getWidth()).isEqualTo(180);
        assertThat(icon.getHeight()).isEqualTo(180);
        assertThat(icon.getRGB(0, 0) >>> 24).isEqualTo(255);
        assertThat(icon.getRGB(179, 179) >>> 24).isEqualTo(255);
    }

    @Test
    @DisplayName("Every shortcut leads to a page that is there, and has its own picture")
    void whenAShortcutIsChosen_thenItsPageOpens() throws Exception {
        MockHttpSession signedIn = logIn(anna);
        JsonNode shortcuts = manifest("en").path("shortcuts");

        assertThat(shortcuts.findValuesAsText("url"))
                .containsExactly("transfers", "requests?open=new-request", "exchange");
        for (JsonNode shortcut : shortcuts) {
            assertThat(page("/" + shortcut.path("url").asText(), signedIn)).contains("<main");
            assertAllIconsAreThere(shortcut.path("icons"));
        }
        assertThat(page("/requests", signedIn)).contains("id=\"new-request\"");
    }

    @ParameterizedTest
    @DisplayName("Whoever has to log in first gets to what they have chosen after that")
    @ValueSource(strings = {"/transfers", "/requests?open=new-request", "/exchange"})
    void whenAShortcutNeedsALogin_thenItLeadsThereAfterwards(String shortcut) throws Exception {
        mockMvc.perform(get(shortcut).session(session)).andExpect(redirectedUrlPattern("**/login"));

        assertThat(enterPassword(session, "anna2026", PASSWORD).andReturn().getResponse().getRedirectedUrl())
                .startsWith("http://localhost" + shortcut);
    }

    @ParameterizedTest
    @DisplayName("The other pages are not kept in mind, and what a page asks for in the background neither")
    @ValueSource(strings = {"/requests/link?asked=5&currency=EUR", "/requests/split", "/transactions/statement"})
    void whenAnotherPageNeedsALogin_thenItLeadsHome(String path) throws Exception {
        mockMvc.perform(get(path).session(session)).andExpect(redirectedUrlPattern("**/login"));

        enterPassword(session, "anna2026", PASSWORD).andExpect(redirectedUrl("/home"));
    }

    @Test
    @DisplayName("The menu can install it, but only if the browser can. Until it says so, the entry is hidden")
    void whenAPageIsOpened_thenItsMenuHasAHiddenEntry() throws Exception {
        assertThat(page("/home", logIn(anna))).contains("<button type=\"button\" data-install hidden>")
                .containsPattern(MANIFEST);
    }
}
