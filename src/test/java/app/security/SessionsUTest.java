package app.security;

import app.device.model.Browser;
import app.exception.RejectedException;
import app.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.session.HttpSessionDestroyedEvent;
import org.springframework.security.web.session.HttpSessionIdChangedEvent;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class SessionsUTest {

    private static final UUID ANNA = UUID.randomUUID();

    private static final UUID BORIS = UUID.randomUUID();

    private static final Browser LAPTOP = new Browser("Firefox", "Linux", false);

    private static final Browser PHONE = new Browser("Safari", "iPhone", true);

    private final SessionRegistryImpl registry = new SessionRegistryImpl();

    private final Sessions sessions = new Sessions(registry);

    @BeforeEach
    void logIn() {
        registry.registerNewSession("anna's laptop", new UserData(ANNA, "anna2026", "old", UserRole.USER, true));
        // Logged in before something about her account changed
        registry.registerNewSession("anna's phone", new UserData(ANNA, "anna2026", "older", UserRole.ADMIN, true));
        registry.registerNewSession("boris's phone", new UserData(BORIS, "boris99", "old", UserRole.USER, true));

        sessions.begin("anna's laptop", LAPTOP);
        sessions.begin("anna's phone", PHONE);
        sessions.begin("boris's phone", PHONE);
    }

    @Test
    void whenTheOthersEnd_thenThisOneStays_andSoDoThoseOfOtherPeople() {
        sessions.endOthers(ANNA, "anna's laptop");

        assertThat(open()).containsExactly("anna's laptop", "boris's phone");
    }

    @Test
    @DisplayName("All of them end, also those from before a change of the password or the role")
    void whenAllEnd_thenOnlyThoseOfOtherPeopleStay() {
        sessions.end(ANNA);

        assertThat(open()).containsExactly("boris's phone");
    }

    @Test
    @DisplayName("Here comes first, whatever was used last, and nobody sees the browsers of others")
    void whenSomebodyLooksAtTheirBrowsers_thenTheOneTheyUseComesFirst() {
        registry.refreshLastRequest("anna's phone");

        List<Device> fromTheLaptop = sessions.getAll(ANNA, "anna's laptop");
        assertThat(fromTheLaptop).extracting(Device::browser).containsExactly(LAPTOP, PHONE);
        assertThat(fromTheLaptop).extracting(Device::here).containsExactly(true, false);
        assertThat(fromTheLaptop).allSatisfy(device -> {
            assertThat(device.since()).isCloseTo(LocalDateTime.now(), within(1, ChronoUnit.MINUTES));
            assertThat(device.lastUsed()).isCloseTo(LocalDateTime.now(), within(1, ChronoUnit.MINUTES));
        });
        assertThat(sessions.getAll(ANNA, "anna's phone")).extracting(Device::browser).containsExactly(PHONE, LAPTOP);
        assertThat(sessions.getAll(BORIS, "boris's phone")).extracting(Device::browser).containsExactly(PHONE);
    }

    @Test
    void whenThereAreSeveralOthers_thenTheOneUsedLastComesFirst() throws InterruptedException {
        Browser work = new Browser("Edge", "Windows", false);
        registry.registerNewSession("anna's work", new UserData(ANNA, "anna2026", "old", UserRole.USER, true));
        sessions.begin("anna's work", work);

        for (String latest : List.of("anna's phone", "anna's work")) {
            Thread.sleep(5);
            registry.refreshLastRequest(latest);
            assertThat(sessions.getAll(ANNA, "anna's laptop")).extracting(Device::browser).containsExactly(
                    LAPTOP, latest.equals("anna's work") ? work : PHONE, latest.equals("anna's work") ? PHONE : work);
        }
    }

    @Test
    void whenOneEnds_thenTheOthersStay() {
        UUID phone = sessions.getAll(ANNA, "anna's laptop").get(1).id();

        assertThat(sessions.end(ANNA, phone)).isEqualTo(PHONE);

        assertThat(open()).containsExactly("anna's laptop", "boris's phone");
        assertThat(sessions.getAll(ANNA, "anna's laptop")).extracting(Device::browser).containsExactly(LAPTOP);
    }

    @Test
    @DisplayName("Twice, by somebody else or by a made-up address: the answer is always the same")
    void whenThereIsNothingToEnd_thenThatIsTheAnswer() {
        UUID phone = sessions.getAll(ANNA, "anna's laptop").get(1).id();

        assertNothingToEnd(BORIS, phone);
        assertThat(open()).hasSize(3);

        sessions.end(ANNA, phone);
        assertNothingToEnd(ANNA, phone);
        assertNothingToEnd(ANNA, UUID.randomUUID());
    }

    private void assertNothingToEnd(UUID user, UUID device) {
        assertThatThrownBy(() -> sessions.end(user, device)).isInstanceOf(RejectedException.class)
                .hasMessage("That browser is not logged in any more.");
    }

    @Test
    @DisplayName("A session gets a new ID when the password changes, and stays the same login")
    void whenTheIdChanges_thenTheLoginStays() {
        UUID laptop = sessions.getAll(ANNA, "anna's laptop").get(0).id();
        HttpSessionIdChangedEvent change =
                new HttpSessionIdChangedEvent(new MockHttpSession(null, "a new ID"), "anna's laptop");

        registry.onApplicationEvent(change);
        sessions.on(change);

        assertThat(sessions.getAll(ANNA, "a new ID")).first().satisfies(device -> {
            assertThat(device.id()).isEqualTo(laptop);
            assertThat(device.here()).isTrue();
        });
    }

    @Test
    @DisplayName("Sessions that nobody has logged in with come and go too")
    void whenTheIdOfAVisitorChanges_thenThereIsStillNoLogin() {
        sessions.on(new HttpSessionIdChangedEvent(new MockHttpSession(null, "after"), "before"));

        registry.registerNewSession("after", new UserData(ANNA, "anna2026", "old", UserRole.USER, true));
        assertThat(sessions.getAll(ANNA, "after")).extracting(Device::browser)
                .containsExactlyInAnyOrder(LAPTOP, PHONE);
    }

    @Test
    @DisplayName("Nothing is kept about a session that is over, or the memory would fill up")
    void whenASessionIsOver_thenItIsForgotten() {
        sessions.on(new HttpSessionDestroyedEvent(new MockHttpSession(null, "anna's phone")));

        // The registry has not heard of it here, so it is not what makes the difference
        assertThat(open()).hasSize(3);
        assertThat(sessions.getAll(ANNA, "anna's laptop")).extracting(Device::browser).containsExactly(LAPTOP);
    }

    private Stream<String> open() {
        return Stream.of("anna's laptop", "anna's phone", "boris's phone")
                .filter(session -> !registry.getSessionInformation(session).isExpired());
    }
}
