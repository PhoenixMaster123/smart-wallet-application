package app.group;

import app.group.model.Debts;
import app.group.model.Debts.Debt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

@DisplayName("Who pays whom, so that everybody in a group is even")
class DebtsUTest {

    /** What is left of a table such as "a 20.00, b -20.00", where minus is what somebody owes. */
    private static Map<String, BigDecimal> balances(String table) {
        Map<String, BigDecimal> balances = new LinkedHashMap<>();
        Arrays.stream(table.split(",")).map(String::strip).filter(part -> !part.isEmpty())
                .map(part -> part.split(" "))
                .forEach(part -> balances.put(part[0], new BigDecimal(part[1])));

        return balances;
    }

    private static String describe(List<Debt<String>> debts) {
        return debts.stream().map(debt -> "%s-%s %s".formatted(debt.from(), debt.to(), debt.amount().toPlainString()))
                .collect(Collectors.joining(", "));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', emptyValue = "", value = {
            // Nobody owes anything
            "''                                            | ''",
            "a 0.00, b 0.00                                | ''",
            // One has paid for all
            "a 20.00, b -10.00, c -10.00                   | b-a 10.00, c-a 10.00",
            // Whoever owes as much as they get is left out
            "a -10.00, b 0.00, c 10.00                     | a-c 10.00",
            // The largest ones first, and of the same size those who joined earlier
            "a -5.00, b 12.00, c -7.00                     | c-b 7.00, a-b 5.00",
            "a -5.00, b -5.00, c 5.00, d 5.00              | a-c 5.00, b-d 5.00",
            // One cent is a debt as well
            "a -0.01, b 0.01                               | a-b 0.01",
            "a 0.02, b -0.01, c -0.01                      | b-a 0.01, c-a 0.01"
    })
    @DisplayName("Everybody is even afterwards")
    void whenTheBalancesAreKnown_thenItIsClearWhoPaysWhom(String balances, String expected) {
        assertThat(describe(Debts.of(balances(balances)))).isEqualTo(expected);
    }

    @Test
    @DisplayName("Whoever pays the largest amounts first would need four payments here. Three are enough")
    void whenSomeAreEvenAmongThemselves_thenTheyDoNotPayTheOthers() {
        List<Debt<String>> debts = Debts.of(balances("a 4.00, b 3.00, c 3.00, d -6.00, e -4.00"));

        assertThat(debts).hasSize(3);
        assertThat(describe(debts)).contains("e-a 4.00", "d-b 3.00", "d-c 3.00");
    }

    @Test
    @DisplayName("No other way needs fewer payments, whatever the balances are")
    void whenTheBalancesAreRandom_thenThereAreAsFewPaymentsAsPossible() {
        Random random = new Random(68);

        for (int round = 0; round < 400; round++) {
            long[] cents = randomCents(random, 2 + random.nextInt(6), 1 + random.nextInt(9));
            Map<String, BigDecimal> balances = new LinkedHashMap<>();
            for (int i = 0; i < cents.length; i++) {
                balances.put("p" + i, BigDecimal.valueOf(cents[i], 2));
            }

            List<Debt<String>> debts = Debts.of(balances);

            assertThat(debts).as("payments for %s", balances).hasSize(fewest(cents, 0));
            assertThat(debts).allSatisfy(debt -> assertThat(debt.amount()).isPositive());
            debts.forEach(debt -> {
                balances.merge(debt.from(), debt.amount(), BigDecimal::add);
                balances.merge(debt.to(), debt.amount().negate(), BigDecimal::add);
            });
            assertThat(balances.values()).allSatisfy(left -> assertThat(left).isZero());
        }
    }

    /** Small numbers, so that some of them are often even among themselves. */
    private static long[] randomCents(Random random, int people, int most) {
        long[] cents = new long[people];
        for (int i = 1; i < people; i++) {
            cents[i] = random.nextInt(2 * most + 1) - most;
            cents[0] -= cents[i];
        }
        return cents;
    }

    /** Another way to find it out, which is much too slow for a page: it tries everybody with everybody. */
    private static int fewest(long[] cents, int person) {
        int next = person;
        while (next < cents.length && cents[next] == 0) {
            next++;
        }
        if (next == cents.length) {
            return 0;
        }

        int fewest = Integer.MAX_VALUE;
        for (int other = next + 1; other < cents.length; other++) {
            if (cents[next] * cents[other] < 0) {
                cents[other] += cents[next];
                fewest = Math.min(fewest, 1 + fewest(cents, next + 1));
                cents[other] -= cents[next];
            }
        }
        return fewest;
    }

    @Test
    @DisplayName("The largest group is no problem either")
    void whenFifteenPeopleOweSomething_thenItIsWorkedOutAtOnce() {
        Map<String, BigDecimal> balances = new LinkedHashMap<>();
        for (int i = 1; i <= 7; i++) {
            balances.put("owes" + i, BigDecimal.valueOf(-i * 1000L - i, 2));
            balances.put("gets" + i, BigDecimal.valueOf(i * 1000L + i, 2));
        }
        balances.put("even", BigDecimal.ZERO);

        List<Debt<String>> debts = Debts.of(balances);

        assertThat(debts).hasSize(7).allSatisfy(debt ->
                assertThat(debt.from().substring(4)).isEqualTo(debt.to().substring(4)));
    }

    @Test
    @DisplayName("Balances that do not add up to nothing are a mistake that nobody should pay for")
    void whenTheBalancesDoNotAddUp_thenNothingIsWorkedOut() {
        assertThatIllegalArgumentException().isThrownBy(() -> Debts.of(balances("a 10.00, b -9.99")));
    }
}
