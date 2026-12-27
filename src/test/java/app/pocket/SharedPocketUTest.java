package app.pocket;

import app.pocket.model.MemberStatus;
import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.model.SharedPocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Whose money is in a pocket that several people save in")
class SharedPocketUTest {

    private static final BigDecimal CENT = new BigDecimal("0.01");

    /** @param parts what the others have added, separated by spaces */
    private static SharedPocket pocket(String balance, String parts) {
        List<PocketMember> members = parts.isBlank() ? List.of() : Arrays.stream(parts.split(" "))
                .map(part -> PocketMember.builder().status(MemberStatus.JOINED)
                        .added(new BigDecimal(part)).remaining(new BigDecimal(part)).build())
                .toList();

        return new SharedPocket(Pocket.builder().balance(new BigDecimal(balance)).build(), members);
    }

    private static List<BigDecimal> remaining(SharedPocket shared) {
        return shared.members().stream().map(PocketMember::getRemaining).toList();
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @ParameterizedTest
    @DisplayName("What its owner has put in is used first, then the others share what is missing")
    @CsvSource({
            "50.00, 10.00 10.00, 30.00, 10.00 10.00",
            "50.00, 10.00 10.00, 30.01, 9.99 10.00",
            "45.00, 5.00 10.00, 36.00, 3.00 6.00",
            "45.00, 5.00 10.00, 45.00, 0.00 0.00",
            "15.00, 5.00 10.00, 15.00, 0.00 0.00",
            "15.00, 5.00 10.00, 0.01, 4.99 10.00",
            "10.00, 0.00 10.00, 5.00, 0.00 5.00",
            "0.03, 0.01 0.01 0.01, 0.02, 0.00 0.00 0.01",
            "20.00, 0.00 0.00, 20.00, 0.00 0.00"
    })
    void whenMoneyIsTakenOut_thenItIsClearWhoseItWas(String balance, String parts, String amount, String left) {
        SharedPocket shared = pocket(balance, parts);

        shared.takeOut(new BigDecimal(amount));

        assertThat(remaining(shared)).extracting(BigDecimal::toPlainString).containsExactly(left.split(" "));
        assertThat(shared.pocket().getBalance()).isEqualByComparingTo(
                new BigDecimal(balance).subtract(new BigDecimal(amount)));
        assertThat(shared.pocket().getTakenOut()).isEqualByComparingTo(amount);
    }

    @Test
    void whenNobodyElseSaves_thenAllOfItIsTheOwners() {
        SharedPocket shared = pocket("12.00", "");

        shared.takeOut(new BigDecimal("5.00"));

        assertThat(shared.pocket().getBalance()).isEqualByComparingTo("7.00");
        assertThat(shared.getOfOwner()).isEqualByComparingTo("7.00");
        assertThat(shared.getOfOthers()).isZero();
        assertThat(shared.isShared()).isFalse();
    }

    @Test
    @DisplayName("Whatever is taken out in whatever steps: no cent appears or disappears, and nobody pays for another")
    void whenItIsTakenOutInManySteps_thenItIsAlwaysExact() {
        Random random = new Random(69);

        for (int round = 0; round < 500; round++) {
            List<BigDecimal> parts = random.ints(1 + random.nextInt(9), 0, 20_000)
                    .mapToObj(cents -> BigDecimal.valueOf(cents, 2)).toList();
            BigDecimal own = BigDecimal.valueOf(random.nextInt(20_000), 2);
            SharedPocket shared = pocket(sum(parts).add(own).toPlainString(),
                    String.join(" ", parts.stream().map(BigDecimal::toPlainString).toList()));
            BigDecimal inIt = shared.pocket().getBalance();

            while (inIt.signum() > 0) {
                List<BigDecimal> before = remaining(shared);
                BigDecimal ofOwner = shared.getOfOwner();
                BigDecimal amount = BigDecimal.valueOf(1 + random.nextInt(inIt.unscaledValue().intValue()), 2);

                shared.takeOut(amount);

                inIt = inIt.subtract(amount);
                List<BigDecimal> after = remaining(shared);
                BigDecimal fromOthers = amount.subtract(ofOwner).max(BigDecimal.ZERO);
                assertThat(shared.pocket().getBalance()).isEqualByComparingTo(inIt);
                assertThat(sum(after)).isEqualByComparingTo(sum(before).subtract(fromOthers));
                assertThat(shared.getOfOwner()).isEqualByComparingTo(ofOwner.subtract(amount).max(BigDecimal.ZERO));
                for (int i = 0; i < before.size(); i++) {
                    BigDecimal taken = before.get(i).subtract(after.get(i));
                    // The exact share is taken * total == part * fromOthers, give or take a cent
                    BigDecimal total = sum(before);
                    assertThat(after.get(i)).isNotNegative();
                    assertThat(taken).isNotNegative();
                    assertThat(taken.multiply(total).subtract(before.get(i).multiply(fromOthers)).abs())
                            .isLessThanOrEqualTo(total.multiply(CENT));
                }
            }
        }
    }
}
