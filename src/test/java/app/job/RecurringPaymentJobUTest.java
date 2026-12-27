package app.job;

import app.card.model.DuePayment;
import app.card.service.RecurringPaymentService;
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
public class RecurringPaymentJobUTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 31);

    @Mock
    private RecurringPaymentService recurringService;

    @InjectMocks
    private RecurringPaymentJob job;

    @Test
    @DisplayName("Something unexpected with one shop does not keep the others from being paid")
    void whenOneOfThemBreaks_thenTheOthersArePaid() {
        DuePayment broken = new DuePayment(UUID.randomUUID(), UUID.randomUUID());
        DuePayment fine = new DuePayment(UUID.randomUUID(), UUID.randomUUID());
        when(recurringService.findDue(DAY)).thenReturn(List.of(broken, fine));
        when(recurringService.payNext(broken, DAY)).thenThrow(new IllegalStateException("The database is away"));
        when(recurringService.payNext(fine, DAY)).thenReturn(true, true, false);

        assertThatCode(() -> job.run(DAY)).doesNotThrowAnyException();

        verify(recurringService, times(1)).payNext(broken, DAY);
        verify(recurringService, times(3)).payNext(fine, DAY);
    }

    @Test
    void whenItRunsByItself_thenItIsAboutToday() {
        job.runToday();

        verify(recurringService).findDue(LocalDate.now());
    }
}
