package app.security;

import app.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class SessionsUTest {

    private static final UUID ANNA = UUID.randomUUID();

    private static final UUID BORIS = UUID.randomUUID();

    private final SessionRegistry registry = new SessionRegistryImpl();

    private final Sessions sessions = new Sessions(registry);

    @BeforeEach
    void logIn() {
        registry.registerNewSession("anna's laptop", new UserData(ANNA, "anna2026", "old", UserRole.USER, true));
        // Logged in before something about her account changed
        registry.registerNewSession("anna's phone", new UserData(ANNA, "anna2026", "older", UserRole.ADMIN, true));
        registry.registerNewSession("boris's phone", new UserData(BORIS, "boris99", "old", UserRole.USER, true));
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

    private Stream<String> open() {
        return Stream.of("anna's laptop", "anna's phone", "boris's phone")
                .filter(session -> !registry.getSessionInformation(session).isExpired());
    }
}
