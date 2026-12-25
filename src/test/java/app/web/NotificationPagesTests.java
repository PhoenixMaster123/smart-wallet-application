package app.web;

import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.repository.NotificationRepository;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.dto.EditProfileRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The list of notifications, and the bell on every page. */
public class NotificationPagesTests extends SignedInPages {

    private static final LocalDateTime NOON = LocalDate.now().atTime(12, 0);

    @Autowired
    private NotificationRepository notificationRepository;

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
    }

    private UUID tell(User owner, String title, String detail, LocalDateTime createdOn, LocalDateTime readOn) {
        UUID id = notificationRepository.save(Notification.builder()
                .owner(owner).kind(NotificationKind.MONEY_RECEIVED).title(title).detail(detail)
                .link("/requests").createdOn(createdOn).readOn(readOn).build()).getId();
        forget();
        return id;
    }

    private UUID tell(User owner, String title) {
        return tell(owner, title, null, NOON, null);
    }

    private Notification find(UUID id) {
        return notificationRepository.findById(id).orElseThrow();
    }

    private static MockHttpServletRequestBuilder read(UUID id) {
        return patch("/notifications/{id}/read", id);
    }

    private static String bellIn(String page) {
        int bell = page.indexOf("href=\"/notifications\"");
        return page.substring(page.lastIndexOf("<a ", bell), page.indexOf("</a>", bell));
    }

    /* ----------------------------------------------------------------- list */

    @Test
    @DisplayName("Everything that is known is on the page, the latest first and by day")
    void whenThereAreNotifications_thenTheyAreListedByDay() throws Exception {
        tell(anna, "boris99 sent you €5.00", "“Taxi”", LocalDate.of(2025, 3, 4).atTime(8, 5), NOON);
        UUID latest = tell(anna, "boris99 asks you for €8.00", "“Pizza & <b>wine</b>”", NOON, null);
        tell(anna, "boris99 sent you €6.00", null, NOON.minusDays(1), NOON);

        String page = page("/notifications", anna);

        assertThat(page).containsSubsequence(
                "Today", "boris99 asks you for €8.00", "12:00", "“Pizza &amp; &lt;b&gt;wine&lt;/b&gt;”",
                "Yesterday", "boris99 sent you €6.00",
                "4 March 2025", "boris99 sent you €5.00", "08:05", "“Taxi”");
        assertThat(page).contains("href=\"/notifications/" + latest + "\"").doesNotContain("name@example.com");
    }

    @Test
    void whenSomebodyElseIsTold_thenNobodyElseSeesIt() throws Exception {
        tell(boris, "anna2026 sent you €5.00");

        assertThat(page("/notifications", anna)).contains("Nothing here yet").doesNotContain("anna2026 sent you",
                "Mark all as read");
        assertThat(bellIn(page("/home", anna))).contains("aria-label=\"Notifications\"").doesNotContain("count");
        assertThat(page("/notifications", boris)).contains("anna2026 sent you €5.00").doesNotContain("Nothing here yet");
    }

    @Test
    void whenThereAreVeryMany_thenTheLatestFiftyAreShown() throws Exception {
        for (int minutes = 0; minutes < 52; minutes++) {
            tell(anna, "Number " + minutes + ".", null, NOON.minusMinutes(minutes), null);
        }

        assertThat(page("/notifications", anna)).contains("Number 0.", "Number 49.", "52 unread")
                .doesNotContain("Number 50.", "Number 51.");
    }

    @Test
    @DisplayName("Only what was not read can be marked as read")
    void whenSomeAreRead_thenOnlyTheOthersStandOut() throws Exception {
        UUID unread = tell(anna, "First one");
        UUID read = tell(anna, "Second one", null, NOON, NOON);

        String page = page("/notifications", anna);

        assertThat(page).contains("1 unread", "Mark all as read", "action=\"/notifications/" + unread + "/read\"")
                .doesNotContain("/notifications/" + read + "/read");
        assertThat(page.split("row-unread", -1)).hasSize(2);
    }

    /* ----------------------------------------------------------------- bell */

    @ParameterizedTest
    @CsvSource({"1, 1", "12, 12", "99, 99", "100, 99+"})
    void whenSomeAreNotRead_thenTheBellCountsThem(int unread, String shown) throws Exception {
        for (int i = 0; i < unread; i++) {
            notificationRepository.save(Notification.builder().owner(anna).kind(NotificationKind.MONEY_RECEIVED)
                    .title("Money").link("/requests").createdOn(NOON).build());
        }
        tell(anna, "An old one", null, NOON, NOON);

        assertThat(bellIn(page("/home", anna))).contains("aria-label=\"Notifications, " + unread + " unread\"",
                ">" + shown + "</span>");
    }

    /* -------------------------------------------------------------- reading */

    @Test
    @DisplayName("Opening one marks it as read and leads to what it is about")
    void whenItIsOpened_thenItIsRead_andLeadsToItsTarget() throws Exception {
        UUID id = tell(anna, "boris99 asks you for €8.00");

        MvcResult opened = send(get("/notifications/{id}", id), anna);

        assertThat(opened.getResponse().getRedirectedUrl()).isEqualTo("/requests");
        LocalDateTime readOn = find(id).getReadOn();
        assertThat(readOn).isBetween(LocalDateTime.now().minusMinutes(1), LocalDateTime.now());

        send(get("/notifications/{id}", id), anna);
        assertThat(find(id).getReadOn()).isEqualTo(readOn);
        assertThat(bellIn(page("/home", anna))).doesNotContain("count");
    }

    @Test
    void whenOneIsMarkedAsRead_thenTheOthersAreNot() throws Exception {
        UUID first = tell(anna, "First one");
        UUID second = tell(anna, "Second one");

        assertThat(sendAndFollow(read(first), anna)).contains("1 unread", "First one");

        assertThat(find(first).getReadOn()).isNotNull();
        assertThat(find(second).getReadOn()).isNull();
    }

    @Test
    void whenAllAreMarkedAsRead_thenOnlyTheOwnOnesAre() throws Exception {
        UUID old = tell(anna, "An old one", null, NOON, NOON.minusDays(3));
        UUID mine = tell(anna, "A new one");
        UUID foreign = tell(boris, "Not hers");

        assertThat(sendAndFollow(patch("/notifications/read"), anna)).contains("A new one", "Everything is read")
                .doesNotContain("Mark all as read", "row-unread");

        assertThat(find(mine).getReadOn()).isNotNull();
        assertThat(find(old).getReadOn()).isEqualTo(NOON.minusDays(3));
        assertThat(find(foreign).getReadOn()).isNull();
    }

    @Test
    void whenItBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        UUID foreign = tell(boris, "Not hers");

        mockMvc.perform(get("/notifications/{id}", foreign).with(user(as(anna, UserRole.USER))))
                .andExpect(status().isNotFound());
        mockMvc.perform(read(foreign).with(csrf()).with(user(as(anna, UserRole.USER))))
                .andExpect(status().isNotFound());

        assertThat(find(foreign).getReadOn()).isNull();
    }

    /* --------------------------------------------------------------- e-mail */

    @Test
    @DisplayName("E-mails follow the address in the profile")
    void whenThereIsAnAddress_thenThePageSaysThatEmailsAreSentToIt() throws Exception {
        assertThat(page("/notifications", anna)).contains("E-mail", "Off", "Add an address")
                .doesNotContain("Change address");

        userService.updateProfile(EditProfileRequest.builder().email("anna@example.org").build(), anna.getId());
        forget();

        assertThat(page("/notifications", anna)).contains("On", "anna@example.org", "Change address")
                .doesNotContain("Add an address");
    }
}
