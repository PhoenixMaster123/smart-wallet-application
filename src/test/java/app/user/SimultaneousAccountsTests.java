package app.user;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.user.model.User;
import app.web.dto.EditProfileRequest;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/** People want the same name or address at the same moment, and only the database can tell who was first. */
class SimultaneousAccountsTests extends CommittedChanges {

    @Test
    void whenAUsernameIsRegisteredTogether_thenOneGetsIt_andTheOthersAreToldSo() throws Exception {
        List<String> told = atOnce(Collections.nCopies(4, orReason(() -> register("dora2026"))));

        assertThat(told).filteredOn("done"::equals).hasSize(1);
        assertThat(told).filteredOn(answer -> !answer.equals("done")).hasSize(3)
                .containsOnly("username: This username is already taken. Choose another one.");
    }

    @Test
    void whenAnAddressIsSavedTogether_thenOneGetsIt_andTheOtherIsToldSo() throws Exception {
        User dora = register("dora2026");
        User emil = register("emil2026");

        for (int round = 0; round < 5; round++) {
            String address = "both" + round + "@example.com";

            assertThat(atOnce(List.of(orReason(() -> save(dora, address)), orReason(() -> save(emil, address)))))
                    .containsExactlyInAnyOrder("done",
                            "email: This e-mail address is already used by another account.");
        }
    }

    private User save(User account, String address) {
        userService.updateProfile(EditProfileRequest.builder().email(address).build(), account.getId());
        return account;
    }

    /** Where the form shows what is wrong, and what that is. Anything but such a message fails the test. */
    private static Callable<String> orReason(Callable<User> request) {
        return () -> {
            try {
                request.call();
                return "done";
            } catch (RejectedException e) {
                return e.getField() + ": " + e.getMessage();
            }
        };
    }
}
