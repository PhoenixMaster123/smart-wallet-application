package app.budget;

import app.budget.model.Budget;
import app.budget.model.BudgetProgress;
import app.budget.model.BudgetState;
import app.transaction.model.TransactionCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** How a budget stands: what is left of it, for how long, and when it is time to be careful. */
class BudgetProgressUTest {

    private static BudgetProgress progress(String limit, String spent, String today) {
        Budget budget = Budget.builder().category(TransactionCategory.GROCERIES).amount(new BigDecimal(limit)).build();
        return BudgetProgress.of(budget, new BigDecimal(spent), LocalDate.parse(today));
    }

    @ParameterizedTest
    @CsvSource({
            "200.00, 0.00, 0, 200.00, FINE",
            "200.00, 84.20, 42, 115.80, FINE",
            "200.00, 159.99, 79, 40.01, FINE",
            "200.00, 160.00, 80, 40.00, CLOSE",
            "200.00, 199.99, 99, 0.01, CLOSE",
            "200.00, 200.00, 100, 0.00, USED_UP",
            "200.00, 200.01, 100, -0.01, EXCEEDED",
            "200.00, 500.00, 250, -300.00, EXCEEDED",
            "0.01, 0.00, 0, 0.01, FINE"
    })
    @DisplayName("Percent are rounded down, and it gets close from 80 on")
    void whenMoneyIsSpent_thenTheBudgetSaysWhereItStands(String limit, String spent, int percent, String left,
                                                         BudgetState state) {
        BudgetProgress progress = progress(limit, spent, "2026-12-25");

        assertThat(progress.getPercent()).isEqualTo(percent);
        assertThat(progress.getLeft()).isEqualByComparingTo(left);
        assertThat(progress.getState()).isEqualTo(state);
    }

    @ParameterizedTest
    @CsvSource({"2026-12-01, 31", "2026-12-25, 7", "2026-12-31, 1", "2027-02-28, 1", "2028-02-28, 2"})
    @DisplayName("Today is one of the days that are left")
    void whenTheMonthGoesOn_thenTheDaysLeftGetFewer(String today, int daysLeft) {
        assertThat(progress("200.00", "0.00", today).daysLeft()).isEqualTo(daysLeft);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            // 115.80 for 7 days are 16.542 a day
            "200.00, 84.20, 2026-12-25, 16.54",
            "200.00, 60.00, 2026-12-25, 20.00",
            "200.00, 84.20, 2026-12-30, 57.90",
            // On the last day it is simply what is left
            "200.00, 84.20, 2026-12-31, -",
            // Less than a cent a day
            "200.00, 199.95, 2026-12-25, -",
            "200.00, 200.00, 2026-12-25, -",
            "200.00, 210.00, 2026-12-25, -"
    })
    @DisplayName("What can be spent on each day is rounded down, so it never adds up to more than what is left")
    void whenThereIsSomethingLeft_thenItIsSharedBetweenTheDays(String limit, String spent, String today,
                                                               BigDecimal perDay) {
        BigDecimal actual = progress(limit, spent, today).getPerDay();

        if (perDay == null) {
            assertThat(actual).isNull();
        } else {
            assertThat(actual).isEqualByComparingTo(perDay);
        }
    }

    @Test
    void whenABudgetHasNoCategory_thenItIsForEverything() {
        BudgetProgress all = BudgetProgress.of(Budget.builder().amount(BigDecimal.TEN).build(), BigDecimal.ONE,
                LocalDate.of(2026, 12, 25));

        assertThat(all.getName()).isEqualTo("Everything");
        assertThat(all.getIcon()).isNotBlank();
        assertThat(progress("1.00", "0.00", "2026-12-25").getName()).isEqualTo("Groceries");
        assertThat(progress("1.00", "0.00", "2026-12-25").getIcon()).isEqualTo("shopping-cart");
    }
}
