package app.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A browser keeps stylesheets, scripts, fonts and icons until one of them changes. */
public class AssetsTests extends SignedInPages {

    /** What a page loads, without the part of the address that names one of the icons. */
    private static final Pattern ASSET = Pattern.compile("(?:src|href)=\"(/[^\"#]+\\.(?:css|js|svg|woff2))[#\"]");

    private static final Pattern PRELOADED =
            Pattern.compile("<link rel=\"preload\" as=\"font\" type=\"font/woff2\" crossorigin href=\"([^\"]+)\">");

    private String page(String path) throws Exception {
        return mockMvc.perform(get(path).with(user("anna2026"))).andReturn().getResponse().getContentAsString();
    }

    private static List<String> all(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(found -> found.group(1)).distinct().toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/login", "/register"})
    @DisplayName("The address of an asset changes with its content, so a kept one is never out of date")
    void whenAPageRenders_thenTheAddressesOfItsAssetsFollowTheirContent(String path) throws Exception {
        assertThat(all(ASSET, page(path))).hasSizeGreaterThanOrEqualTo(8)
                .allSatisfy(asset -> assertThat(asset).matches("/.+-[0-9a-f]{32}\\.\\w+"));
    }

    @Test
    @DisplayName("Assets are kept for a year, and load for people who are not signed in")
    void whenABrowserLoadsTheAssetsOfAPage_thenItMayKeepThem() throws Exception {
        for (String asset : all(ASSET, page("/login"))) {
            mockMvc.perform(get(asset)).andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, public"));
        }
    }

    @Test
    @DisplayName("Pages are not kept: what they show belongs to one person")
    void whenABrowserLoadsAPage_thenItMayNotKeepIt() throws Exception {
        mockMvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    @Test
    @DisplayName("The two fonts of every page load at once, under the address the stylesheet asks for")
    void whenAPageRenders_thenItsFontsAreTheOnesOfTheStylesheet() throws Exception {
        String html = page("/login");
        String tokens = all(ASSET, html).stream().filter(asset -> asset.startsWith("/css/tokens")).findFirst().orElseThrow();
        String styles = mockMvc.perform(get(tokens)).andReturn().getResponse().getContentAsString();

        List<String> fonts = all(PRELOADED, html);

        assertThat(fonts).hasSize(2);
        assertThat(fonts).allSatisfy(font -> assertThat(styles).contains("url(\"%s\")".formatted(font)));
    }
}
