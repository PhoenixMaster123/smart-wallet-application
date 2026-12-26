package app.job;

import app.subscription.service.PlanRenewalService;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class PlanRenewalJobUTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 31);

    @Mock
    private PlanRenewalService renewalService;

    @InjectMocks
    private PlanRenewalJob job;

    @Test
    @DisplayName("Something unexpected with one plan does not keep the others from going on")
    void whenOneOfThemBreaks_thenTheOthersAreRenewed() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        when(renewalService.findDue(DAY)).thenReturn(List.of(broken, fine));
        doThrow(new IllegalStateException("The database is away")).when(renewalService).bringUpToDate(broken, DAY);

        assertThatCode(() -> job.run(DAY)).doesNotThrowAnyException();

        verify(renewalService).bringUpToDate(fine, DAY);
    }

    @Test
    void whenItRunsByItself_thenItIsAboutToday() {
        job.runToday();

        verify(renewalService).findDue(LocalDate.now());
    }
}
