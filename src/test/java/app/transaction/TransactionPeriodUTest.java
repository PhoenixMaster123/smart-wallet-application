package app.transaction;

import app.transaction.model.TransactionPeriod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

public class TransactionPeriodUTest {

    @ParameterizedTest
    @DisplayName("A period starts on its first day and ends before the first day that is not part of it")
    @CsvSource({
            "DAYS_30,    2026-03-31, 2026-03-02, 2026-04-01",
            "DAYS_90,    2026-03-31, 2026-01-01, 2026-04-01",
            "THIS_MONTH, 2026-03-31, 2026-03-01, 2026-04-01",
            // February is shorter, and one month before 31 March does not exist
            "LAST_MONTH, 2026-03-31, 2026-02-01, 2026-03-01",
            "LAST_MONTH, 2026-01-15, 2025-12-01, 2026-01-01",
            "THIS_YEAR,  2026-01-01, 2026-01-01, 2026-01-02",
            "LAST_YEAR,  2028-12-31, 2027-01-01, 2028-01-01",
            "LAST_YEAR,  2029-06-30, 2028-01-01, 2029-01-01"
    })
    void whenAPeriodIsAskedFor_thenItCoversWholeDays(TransactionPeriod period, LocalDate today,
                                                     LocalDate from, LocalDate until) {
        assertThat(period.from(today)).isEqualTo(from);
        assertThat(period.until(today)).isEqualTo(until);
    }
}
