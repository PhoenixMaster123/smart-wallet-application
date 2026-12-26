package app.job;

import app.pocket.service.SavingService;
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
public class SavingJobUTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 31);

    @Mock
    private SavingService savingService;

    @InjectMocks
    private SavingJob job;

    @Test
    @DisplayName("Something unexpected with one pocket does not keep the others from being filled")
    void whenOneOfThemBreaks_thenTheOthersAreFilled() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        when(savingService.findDue(DAY)).thenReturn(List.of(broken, fine));
        when(savingService.saveNext(broken, DAY)).thenThrow(new IllegalStateException("The database is away"));
        when(savingService.saveNext(fine, DAY)).thenReturn(true, true, false);

        assertThatCode(() -> job.run(DAY)).doesNotThrowAnyException();

        verify(savingService, times(1)).saveNext(broken, DAY);
        verify(savingService, times(3)).saveNext(fine, DAY);
    }

    @Test
    void whenItRunsByItself_thenItIsAboutToday() {
        job.runToday();

        verify(savingService).findDue(LocalDate.now());
    }
}
