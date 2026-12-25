package app.schedule;

import app.schedule.model.Frequency;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

public class FrequencyUTest {

    @ParameterizedTest(name = "{0} from {1}: after {2} comes {3}")
    @CsvSource({
            "WEEKLY, 2026-12-28, 2026-12-28, 2027-01-04",
            "WEEKLY, 2026-12-28, 2027-01-03, 2027-01-04",
            "WEEKLY, 2026-12-28, 2027-01-04, 2027-01-11",
            "WEEKLY, 2026-12-28, 2027-01-05, 2027-01-11",
            "MONTHLY, 2027-01-15, 2027-01-15, 2027-02-15",
            "MONTHLY, 2027-01-15, 2027-02-14, 2027-02-15",
            "MONTHLY, 2027-01-15, 2027-02-15, 2027-03-15",
            "MONTHLY, 2027-01-15, 2027-02-16, 2027-03-15",
            "MONTHLY, 2026-12-31, 2026-12-31, 2027-01-31",
            "MONTHLY, 2026-12-31, 2027-06-12, 2027-06-30",
            "MONTHLY, 2028-01-30, 2028-01-30, 2028-02-29",
            "MONTHLY, 2028-01-30, 2028-02-29, 2028-03-30",
    })
    void whenADateHasPassed_thenTheNextOneIsCountedFromTheFirst(Frequency frequency, LocalDate first, LocalDate day,
                                                                LocalDate next) {
        assertThat(frequency.after(first, day)).isEqualTo(next);
    }

    @Test
    @DisplayName("From the 31st: the last day of shorter months, and the 31st again afterwards")
    void whenMonthsAreShorter_thenTheDayComesBackAfterThem() {
        LocalDate first = LocalDate.of(2027, 1, 31);

        assertThat(Stream.iterate(first, day -> Frequency.MONTHLY.after(first, day)).limit(12))
                .extracting(LocalDate::toString)
                .containsExactly("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30", "2027-05-31", "2027-06-30",
                        "2027-07-31", "2027-08-31", "2027-09-30", "2027-10-31", "2027-11-30", "2027-12-31");
    }

    @Test
    void whenItIsOnlyOnce_thenThereIsNoNextDate() {
        LocalDate day = LocalDate.of(2027, 1, 31);

        assertThat(Frequency.ONCE.after(day, day)).isNull();
    }
}
