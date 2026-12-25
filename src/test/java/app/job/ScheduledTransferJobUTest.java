package app.job;

import app.schedule.service.ScheduledTransferService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class ScheduledTransferJobUTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 31);

    @Mock
    private ScheduledTransferService scheduleService;

    @InjectMocks
    private ScheduledTransferJob job;

    @Test
    @DisplayName("Something unexpected with one of them does not keep the others from being paid")
    void whenOneOfThemBreaks_thenTheOthersArePaid() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        when(scheduleService.findDue(DAY)).thenReturn(List.of(broken, fine));
        when(scheduleService.payNext(broken, DAY)).thenThrow(new IllegalStateException("The database is away"));
        when(scheduleService.payNext(fine, DAY)).thenReturn(true, true, false);

        assertThatCode(() -> job.run(DAY)).doesNotThrowAnyException();

        verify(scheduleService, times(1)).payNext(broken, DAY);
        verify(scheduleService, times(3)).payNext(fine, DAY);
    }

    @Test
    void whenItRunsByItself_thenItIsAboutToday() {
        job.runToday();

        verify(scheduleService).findDue(LocalDate.now());
    }
}
