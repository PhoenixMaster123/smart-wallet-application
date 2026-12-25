package app.request;

import app.request.model.Split;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

public class SplitUTest {

    private static final List<String> PEOPLE = IntStream.rangeClosed(1, 12).mapToObj(i -> "friend" + i).toList();

    @ParameterizedTest
    @CsvSource({
            "10.00, 2, true, 3.34, '3.33 3.33'",
            "10.01, 2, true, 3.34, '3.34 3.33'",
            "10.00, 3, false, , '3.34 3.33 3.33'",
            "9.00, 2, true, 3.00, '3.00 3.00'",
            "9, 2, true, 3.00, '3.00 3.00'",
            "12.50, 1, false, , '12.50'",
            "0.02, 2, true, 0.01, '0.01 0.00'"
    })
    @DisplayName("Cents that are left over go to the one who divides the bill first")
    void whenABillIsDivided_thenEverybodyPaysTheSame_exceptForCents(BigDecimal total, int others, boolean sharing,
                                                                    BigDecimal own, String shares) {
        Split split = Split.of(total, PEOPLE.subList(0, others), sharing);

        assertThat(split.own()).isEqualTo(own);
        assertThat(split.shares()).extracting(share -> share.amount().toString()).containsExactly(shares.split(" "));
        assertThat(split.shares()).extracting(Split.Share::person).isEqualTo(PEOPLE.subList(0, others));
    }

    @Test
    void whateverTheTotalIs_thenTheSharesAddUpToExactlyThat() {
        for (int cents = 1; cents <= 700; cents++) {
            for (int others = 1; others <= PEOPLE.size(); others++) {
                for (boolean sharing : new boolean[]{true, false}) {
                    BigDecimal total = BigDecimal.valueOf(cents, 2);

                    Split split = Split.of(total, PEOPLE.subList(0, others), sharing);

                    List<BigDecimal> shares = split.shares().stream().map(Split.Share::amount).toList();
                    BigDecimal largest = sharing ? split.own() : shares.get(0);
                    BigDecimal smallest = shares.get(others - 1);
                    assertThat(split.getRequested().add(sharing ? split.own() : BigDecimal.ZERO)).isEqualTo(total);
                    assertThat(shares).allMatch(share -> share.compareTo(largest) <= 0)
                            .allMatch(share -> share.compareTo(smallest) >= 0);
                    assertThat(largest.subtract(smallest)).isLessThanOrEqualTo(new BigDecimal("0.01"));
                }
            }
        }
    }
}
