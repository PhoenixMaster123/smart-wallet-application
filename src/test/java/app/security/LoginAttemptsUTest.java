package app.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginAttemptsUTest {

    private static final Instant START = Instant.parse("2026-12-26T10:00:00Z");

    private final Clock clock = mock(Clock.class);

    private final LoginAttempts attempts = new LoginAttempts(clock);

    private final UUID anna = UUID.randomUUID();

    LoginAttemptsUTest() {
        after(Duration.ZERO);
    }

    @Test
    @DisplayName("Five attempts are allowed. After that nobody can even try the right password")
    void whenThereWereFiveAttempts_thenTheNextIsRefused() {
        assertThat(IntStream.range(0, 5).allMatch(attempt -> attempts.begin(anna))).isTrue();

        assertThat(attempts.begin(anna)).isFalse();
        assertThat(attempts.begin(anna)).isFalse();
    }

    @Test
    void whenSomebodyHasUsedUpTheirAttempts_thenOthersHaveTheirs() {
        useUp();

        assertThat(attempts.begin(UUID.randomUUID())).isTrue();
    }

    @Test
    @DisplayName("Whoever goes on trying during the pause does not make it longer")
    void whenThePauseIsOver_thenAttemptsAreAllowedAgain() {
        useUp();

        after(Duration.ofMinutes(13));
        assertThat(attempts.begin(anna)).isFalse();
        after(Duration.ofMinutes(14));
        assertThat(attempts.begin(anna)).isFalse();

        after(Duration.ofMinutes(15));
        assertThat(IntStream.range(0, 5).allMatch(attempt -> attempts.begin(anna))).isTrue();
        assertThat(attempts.begin(anna)).isFalse();
    }

    @Test
    void whenOneSucceeds_thenTheCountStartsAgain() {
        IntStream.range(0, 4).forEach(attempt -> attempts.begin(anna));

        attempts.succeeded(anna);

        assertThat(IntStream.range(0, 5).allMatch(attempt -> attempts.begin(anna))).isTrue();
        assertThat(attempts.begin(anna)).isFalse();
    }

    @Test
    @DisplayName("Attempts that are made at the same time do not slip through together")
    void whenManyAreMadeAtOnce_thenOnlyFiveAreAllowed() {
        assertThat(IntStream.range(0, 2_000).parallel().filter(attempt -> attempts.begin(anna)).count()).isEqualTo(5);
    }

    private void useUp() {
        IntStream.range(0, 5).forEach(attempt -> attempts.begin(anna));
    }

    private void after(Duration time) {
        when(clock.instant()).thenReturn(START.plus(time));
    }
}
