package app.report;

import app.analytics.model.AmountShare;
import app.analytics.model.WeeklyTotal;
import app.exchange.service.ExchangeRates;
import app.report.model.CountShare;
import app.report.model.CurrencyShare;
import app.report.model.DayTotal;
import app.report.model.Held;
import app.report.model.PlanCount;
import app.report.model.PlatformReport;
import app.report.repository.ReportRepository;
import app.report.service.ReportService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What the report makes of the totals from the database. One euro buys two dollars. */
@ExtendWith(MockitoExtension.class)
public class ReportServiceUTest {

    /** A Friday. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 11, 26);

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");

    @Mock
    private ReportRepository reportRepository;

    private ReportService reportService;

    @BeforeEach
    void setUp() {
        reportService = new ReportService(reportRepository,
                new ExchangeRates(TODAY, Map.of(USD, new BigDecimal("2"))));
    }

    private PlatformReport reportOn(DayTotal... totals) {
        when(reportRepository.sumTransactions(any())).thenReturn(List.of(totals));
        return reportService.create(TODAY);
    }

    private static DayTotal paid(LocalDate day, TransactionCategory category, long count, String amount) {
        return new DayTotal(day, TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED, category, "", null,
                EUR, count, new BigDecimal(amount), BigDecimal.ZERO);
    }

    private static DayTotal received(LocalDate day, TransactionCategory category, String amount) {
        return new DayTotal(day, TransactionType.DEPOSIT, TransactionStatus.SUCCEEDED, category, "", null,
                EUR, 1, new BigDecimal(amount), BigDecimal.ZERO);
    }

    private static DayTotal failed(LocalDate day, String reason, long count) {
        return new DayTotal(day, TransactionType.WITHDRAWAL, TransactionStatus.FAILED, TransactionCategory.GROCERIES, "",
                reason, EUR, count, new BigDecimal("1000"), BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Wallets and pockets count together, and the currency that is worth the most comes first")
    void whenThereAreSeveralCurrencies_thenTheyAddUpInEuros() {
        when(reportRepository.sumWallets()).thenReturn(List.of(
                new Held(USD, 2, new BigDecimal("200.00")), new Held(EUR, 5, new BigDecimal("120.00"))));
        when(reportRepository.sumPockets()).thenReturn(List.of(new Held(EUR, 3, new BigDecimal("30.00"))));

        PlatformReport report = reportService.create(TODAY);

        assertThat(report.held()).isEqualByComparingTo("250.00");
        assertThat(report.wallets()).isEqualTo(7);
        assertThat(report.pockets()).isEqualTo(3);
        assertThat(report.currencies()).containsExactly(
                new CurrencyShare(EUR, new BigDecimal("150.00"), 0.6),
                new CurrencyShare(USD, new BigDecimal("200.00"), 0.4));
    }

    @Test
    @DisplayName("What people send each other counts once, and money that stays with somebody does not count")
    void whenPeoplePay_thenItIsAddedUpByCategory() {
        PlatformReport report = reportOn(
                paid(TODAY, TransactionCategory.TRANSFER, 3, "60.00"),
                received(TODAY, TransactionCategory.TRANSFER, "60.00"),
                paid(TODAY, TransactionCategory.EXCHANGE, 2, "80.00"),
                received(TODAY, TransactionCategory.TOP_UP, "90.00"),
                paid(TODAY.minusDays(4), TransactionCategory.GROCERIES, 1, "30.00"),
                // Dollars that were worth €8.00, and four older ones for which nobody knows
                new DayTotal(TODAY, TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                        TransactionCategory.GROCERIES, "", null, USD, 1, new BigDecimal("8.00"), new BigDecimal("4.00")));

        assertThat(report.payments()).isEqualTo(5);
        assertThat(report.paid()).isEqualByComparingTo("100.00");
        assertThat(report.categories())
                .extracting(AmountShare::getName, AmountShare::getAmount, AmountShare::getShare).containsExactly(
                        tuple("Transfers", new BigDecimal("60.00"), 0.6),
                        tuple("Groceries", new BigDecimal("40.00"), 0.4));
    }

    @Test
    @DisplayName("Thirty days with today are counted, although the chart needs more")
    void whenPaymentsAreOlder_thenTheyAreOnlyInTheChart() {
        PlatformReport report = reportOn(
                paid(FIRST_DAY, TransactionCategory.GROCERIES, 1, "3.00"),
                paid(FIRST_DAY.minusDays(1), TransactionCategory.GROCERIES, 1, "4.00"),
                failed(FIRST_DAY, "Not enough funds", 1),
                failed(FIRST_DAY.minusDays(1), "Not enough funds", 1));

        assertThat(report.payments()).isEqualTo(2);
        assertThat(report.paid()).isEqualByComparingTo("3.00");
        assertThat(report.failed()).isEqualTo(1);
        // Both are in the week of 23 November
        assertThat(report.chart().weeks()).extracting(WeeklyTotal::getMoneyOut).contains(new BigDecimal("7.00"));
        verify(reportRepository).countPeople(FIRST_DAY.atStartOfDay());
    }

    @Test
    void whenPaymentsFail_thenTheReportSaysHowMany_andWhy() {
        PlatformReport report = reportOn(
                paid(TODAY, TransactionCategory.TRANSFER, 17, "170.00"),
                failed(TODAY, "Card is frozen", 1),
                failed(TODAY, "Not enough funds", 1),
                failed(TODAY.minusDays(3), "Not enough funds", 1));

        assertThat(report.payments()).isEqualTo(20);
        assertThat(report.failed()).isEqualTo(3);
        assertThat(report.failedShare()).isEqualTo(0.15);
        assertThat(report.paid()).isEqualByComparingTo("170.00");
        assertThat(report.reasons()).containsExactly(
                new CountShare("Not enough funds", 2, 2 / 3.0), new CountShare("Card is frozen", 1, 1 / 3.0));
    }

    @Test
    void whenThereAreManyReasons_thenTheFiveMostFrequentAreShown() {
        PlatformReport report = reportOn(IntStream.rangeClosed(1, 7)
                .mapToObj(count -> failed(TODAY, "Reason " + count, count)).toArray(DayTotal[]::new));

        assertThat(report.failed()).isEqualTo(28);
        assertThat(report.reasons()).extracting(CountShare::name)
                .containsExactly("Reason 7", "Reason 6", "Reason 5", "Reason 4", "Reason 3");
        assertThat(report.reasons().get(0).share()).isEqualTo(0.25);
    }

    @Test
    @DisplayName("Top-ups come in, card payments and plans go out, and what people send each other stays")
    void whenMoneyComesAndGoes_thenTheChartShowsItByWeek() {
        LocalDate monday = LocalDate.of(2026, 12, 21);

        PlatformReport report = reportOn(
                received(monday.minusDays(1), TransactionCategory.TOP_UP, "50.00"),
                received(monday, TransactionCategory.TOP_UP, "100.00"),
                paid(monday, TransactionCategory.SUBSCRIPTION, 1, "19.99"),
                paid(TODAY, TransactionCategory.GROCERIES, 2, "30.01"),
                paid(TODAY, TransactionCategory.TRANSFER, 1, "500.00"),
                received(TODAY, TransactionCategory.TRANSFER, "500.00"),
                paid(TODAY, TransactionCategory.POCKET, 1, "600.00"),
                received(TODAY, TransactionCategory.EXCHANGE, "700.00"),
                failed(TODAY, "Not enough funds", 1));

        assertThat(report.chart().weeks()).hasSize(8);
        assertThat(report.chart().weeks().get(0).getStart()).isEqualTo(LocalDate.of(2026, 11, 2));
        assertThat(report.chart().weeks().subList(6, 8))
                .extracting(WeeklyTotal::getStart, WeeklyTotal::getMoneyIn, WeeklyTotal::getMoneyOut).containsExactly(
                        tuple(monday.minusWeeks(1), new BigDecimal("50.00"), new BigDecimal("0.00")),
                        tuple(monday, new BigDecimal("100.00"), new BigDecimal("50.00")));
        assertThat(report.chart().range()).isEqualByComparingTo("150.00");
        verify(reportRepository).sumTransactions(LocalDate.of(2026, 11, 2).atStartOfDay());
    }

    @Test
    @DisplayName("Older transactions have no category, but their description tells it")
    void whenTransactionsHaveNoCategory_thenTheyAreRecognised() {
        PlatformReport report = reportOn(
                older(TransactionType.WITHDRAWAL, "Transfer anna2026 <> boris99 (5.00 EUR)", "5.00"),
                older(TransactionType.WITHDRAWAL, "Upgrade request for MONTHLY PREMIUM", "19.99"),
                older(TransactionType.DEPOSIT, "Top-up 40.00 EUR", "40.00"));

        assertThat(report.categories()).extracting(AmountShare::getName).containsExactly("Subscriptions", "Transfers");
        assertThat(report.chart().weeks().get(7).getMoneyIn()).isEqualByComparingTo("40.00");
        assertThat(report.chart().weeks().get(7).getMoneyOut()).isEqualByComparingTo("19.99");
    }

    private static DayTotal older(TransactionType type, String description, String amount) {
        return new DayTotal(TODAY, type, TransactionStatus.SUCCEEDED, null, description, null, EUR, 1,
                BigDecimal.ZERO, new BigDecimal(amount));
    }

    @Test
    @DisplayName("Every plan is listed, from the smallest to the largest, even if nobody is on it")
    void whenSomePlansAreInUse_thenTheOthersAreListedAsWell() {
        when(reportRepository.countPlans()).thenReturn(List.of(
                new PlanCount(SubscriptionType.ULTIMATE, 1), new PlanCount(SubscriptionType.DEFAULT, 3)));

        assertThat(reportService.create(TODAY).plans()).containsExactly(new CountShare("Standard", 3, 0.75),
                new CountShare("Premium", 0, 0), new CountShare("Ultimate", 1, 0.25));
    }

    @Test
    @DisplayName("Every payment for a plan counts, whether for a new one or for another month")
    void whenPlansArePaid_thenThePaymentsAreAddedUp() {
        PlatformReport report = reportOn(
                paid(TODAY, TransactionCategory.SUBSCRIPTION, 2, "69.98"),
                paid(FIRST_DAY, TransactionCategory.SUBSCRIPTION, 1, "19.99"),
                paid(FIRST_DAY.minusDays(1), TransactionCategory.SUBSCRIPTION, 1, "49.99"),
                paid(TODAY, TransactionCategory.GROCERIES, 1, "5.00"));

        assertThat(report.paidForPlans()).isEqualByComparingTo("89.97");
    }

    @Test
    void whenThereIsNothingYet_thenEverythingIsZero() {
        PlatformReport report = reportService.create(TODAY);

        assertThat(report.held()).isZero();
        assertThat(report.paid()).isZero();
        assertThat(report.paidForPlans()).isZero();
        assertThat(report.failedShare()).isZero();
        assertThat(report.currencies()).isEmpty();
        assertThat(report.categories()).isEmpty();
        assertThat(report.reasons()).isEmpty();
        assertThat(report.plans()).extracting(CountShare::share).containsOnly(0.0);
        assertThat(report.chart().axis()).isEqualTo(0.5);
    }
}
