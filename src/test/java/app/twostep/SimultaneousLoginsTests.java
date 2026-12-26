package app.twostep;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.twostep.model.AuthenticatorKey;
import app.twostep.service.TwoStepService;
import app.user.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/** Codes that are entered at the same moment, for example by their owner and by somebody who has seen them. */
class SimultaneousLoginsTests extends CommittedChanges {

    private static final AuthenticatorKey KEY = AuthenticatorKey.create();

    @Autowired
    private TwoStepService twoStepService;

    private User dora;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
    }

    @AfterEach
    void turnOff() {
        twoStepService.turnOff(dora.getId(), "123123");
    }

    /** What the app shows now, or that many codes later. */
    private static String code(int later) {
        return KEY.codeFor(AuthenticatorKey.stepAt(Instant.now()) + later);
    }

    @Test
    void whenACodeIsEnteredTogether_thenItWorksOnce() throws Exception {
        twoStepService.turnOn(dora.getId(), KEY, code(0));
        String code = code(1);

        assertThat(atOnce(Collections.nCopies(8, () -> twoStepService.accepts(dora.getId(), code))))
                .containsOnlyOnce(true);
    }

    @Test
    void whenARecoveryCodeIsEnteredTogether_thenItWorksOnce() throws Exception {
        List<String> recoveryCodes = twoStepService.turnOn(dora.getId(), KEY, code(0));

        assertThat(atOnce(Collections.nCopies(8, () -> twoStepService.accepts(dora.getId(), recoveryCodes.get(3)))))
                .containsOnlyOnce(true);
        assertThat(twoStepService.find(dora.getId()).orElseThrow().getRecoveryCodes()).hasSize(7);
    }

    @Test
    @DisplayName("Whoever clicks twice gets the recovery codes once, and those are the ones that work")
    void whenItIsTurnedOnTogether_thenItIsOnOnce() throws Exception {
        String code = code(0);

        Callable<List<String>> click = () -> turnOn(code);

        List<List<String>> recoveryCodes = atOnce(Collections.nCopies(4, click))
                .stream().filter(Objects::nonNull).toList();

        assertThat(recoveryCodes).hasSize(1);
        assertThat(twoStepService.accepts(dora.getId(), recoveryCodes.get(0).get(0))).isTrue();
    }

    /** Null if it was turned down with a reason that the page can show. Anything else fails the test. */
    private List<String> turnOn(String code) {
        try {
            return twoStepService.turnOn(dora.getId(), KEY, code);
        } catch (RejectedException e) {
            assertThat(e).hasMessage("Two-step login is already on.");
            return null;
        }
    }
}
