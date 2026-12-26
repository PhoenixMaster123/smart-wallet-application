package app.twostep;

import app.twostep.model.AuthenticatorKey;
import app.twostep.model.TwoStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TwoStepUTest {

    private static final Instant NOW = Instant.parse("2026-12-26T10:00:10Z");

    private static final AuthenticatorKey KEY =
            new AuthenticatorKey("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    private final TwoStep twoStep = TwoStep.builder().secret(KEY.secret()).build();

    @ParameterizedTest
    @CsvSource({"-2, false", "-1, true", "0, true", "1, true", "2, false"})
    @DisplayName("The clock of a phone may be up to one code ahead or behind")
    void whenThePhoneShowsAnotherCode_thenOnlyTheNeighboursWork(int stepsLater, boolean accepted) {
        assertThat(twoStep.accepts(codeOf(stepsLater), NOW)).isEqualTo(accepted);
    }

    @Test
    @DisplayName("Each code works once, so nobody can use one that they have seen being typed")
    void whenACodeWasUsed_thenOnlyLaterOnesWork() {
        assertThat(twoStep.accepts(codeOf(0), NOW)).isTrue();

        assertThat(twoStep.accepts(codeOf(0), NOW)).isFalse();
        assertThat(twoStep.accepts(codeOf(-1), NOW)).as("one from before it").isFalse();
        assertThat(twoStep.accepts(codeOf(1), NOW)).isTrue();
    }

    @Test
    void whenACodeIsRefused_thenTheRightOneStillWorks() {
        assertThat(twoStep.accepts("000000", NOW)).isFalse();
        assertThat(twoStep.accepts("", NOW)).isFalse();

        assertThat(twoStep.accepts(codeOf(-1), NOW)).isTrue();
    }

    private static String codeOf(int stepsLater) {
        return KEY.codeFor(AuthenticatorKey.stepAt(NOW) + stepsLater);
    }
}
