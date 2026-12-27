package app.job;

import app.exchange.DailyRatesUTest;
import app.exchange.ExchangeRatesUTest;
import app.exchange.client.EuropeanCentralBankClient;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.ExchangeRates;
import app.exchange.service.RateAlertService;
import app.exchange.service.RateHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class ExchangeRatesJobUTest {

    /** After the day of the rates in use. */
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 28);
    private static final LocalDate TUESDAY = LocalDate.of(2026, 12, 29);

    @Mock
    private EuropeanCentralBankClient centralBank;

    @Mock
    private RateAlertService alertService;

    @Mock
    private ExchangeOrderService orderService;

    private final ExchangeRates exchangeRates = ExchangeRatesUTest.rates();

    private final RateHistory history = new RateHistory(exchangeRates);

    private ExchangeRatesJob job;

    @BeforeEach
    void setUp() {
        job = new ExchangeRatesJob(centralBank, exchangeRates, history, alertService, orderService);
    }

    private static byte[] ratesOf(LocalDate day) {
        return DailyRatesUTest.published(day, "1.08").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("The file with the last months is larger, so it is only loaded when there are new rates")
    void whenThereIsNothingNew_thenTheHistoryIsNotLoadedAgain() {
        when(centralBank.getDailyRates()).thenReturn(ratesOf(MONDAY), ratesOf(MONDAY), ratesOf(TUESDAY));
        when(centralBank.getRecentRates()).thenReturn(ratesOf(MONDAY), ratesOf(TUESDAY));

        job.update();
        job.update();
        verify(centralBank, times(1)).getRecentRates();

        job.update();
        verify(centralBank, times(2)).getRecentRates();
        assertThat(history.isOutdated()).isFalse();
    }

    @Test
    @DisplayName("If the bank does not answer it is asked only once, so the application does not start late")
    void whenTheBankIsAway_thenItIsNotAskedForTheHistoryAsWell() {
        when(centralBank.getDailyRates()).thenThrow(new IllegalStateException("Read timed out"));

        assertThatCode(job::update).doesNotThrowAnyException();

        verify(centralBank, never()).getRecentRates();
        verify(alertService).getReached();
    }

    @Test
    void whenTheHistoryCannotBeLoaded_thenTheNewRatesApplyAnyway_andTheNextRunTriesAgain() {
        when(centralBank.getDailyRates()).thenReturn(ratesOf(MONDAY));
        when(centralBank.getRecentRates()).thenThrow(new IllegalStateException("Read timed out"))
                .thenReturn("We are updating our website".getBytes(StandardCharsets.UTF_8), ratesOf(MONDAY));

        assertThatCode(job::update).doesNotThrowAnyException();
        assertThat(exchangeRates.getDate()).isEqualTo(MONDAY);
        verify(alertService).getReached();

        assertThatCode(job::update).doesNotThrowAnyException();
        assertThat(history.isOutdated()).isTrue();

        job.update();
        assertThat(history.isOutdated()).isFalse();
    }

    @Test
    @DisplayName("Something unexpected with one alert does not keep the others from being told")
    void whenOneAlertBreaks_thenTheOthersAreTold() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        when(centralBank.getDailyRates()).thenReturn(ratesOf(MONDAY));
        when(centralBank.getRecentRates()).thenReturn(ratesOf(MONDAY));
        when(alertService.getReached()).thenReturn(List.of(broken, fine));
        doThrow(new IllegalStateException("The database is away")).when(alertService).tell(broken);

        assertThatCode(job::update).doesNotThrowAnyException();

        verify(alertService).tell(broken);
        verify(alertService).tell(fine);
    }

    @Test
    @DisplayName("Something unexpected with one waiting exchange does not keep the others from being made")
    void whenOneExchangeBreaks_thenTheOthersAreMade() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        when(centralBank.getDailyRates()).thenThrow(new IllegalStateException("Read timed out"));
        when(orderService.getReached()).thenReturn(List.of(broken, fine));
        doThrow(new IllegalStateException("The database is away")).when(orderService).carryOut(broken);

        assertThatCode(job::update).doesNotThrowAnyException();

        verify(orderService).carryOut(broken);
        verify(orderService).carryOut(fine);
    }
}
