package app.report.service;

import app.analytics.model.WeeklyChart;
import app.analytics.service.AnalyticsService;
import app.exchange.service.ExchangeRates;
import app.language.Texts;
import app.report.model.CountShare;
import app.report.model.CurrencyShare;
import app.report.model.DayTotal;
import app.report.model.Held;
import app.report.model.PlanCount;
import app.report.model.PlatformReport;
import app.report.repository.ReportRepository;
import app.subscription.model.SubscriptionType;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What happens on the whole platform, for the people who run it. */
@Service
public class ReportService {

    /** With today. */
    private static final int DAYS = 30;

    private static final int REASONS_SHOWN = 5;

    private final ReportRepository reportRepository;
    private final ExchangeRates exchangeRates;

    @Autowired
    public ReportService(ReportRepository reportRepository, ExchangeRates exchangeRates) {
        this.reportRepository = reportRepository;
        this.exchangeRates = exchangeRates;
    }

    // One transaction, so that all figures are from the same moment
    @Transactional(readOnly = true)
    public PlatformReport create(LocalDate today) {

        LocalDate firstDay = today.minusDays(DAYS - 1L);
        List<Held> wallets = reportRepository.sumWallets();
        List<Held> pockets = reportRepository.sumPockets();
        List<CurrencyShare> currencies = share(Stream.concat(wallets.stream(), pockets.stream())
                .collect(Collectors.toMap(Held::currency, Held::amount, BigDecimal::add)));

        // The chart reaches further back than the payments do
        List<DayTotal> totals = reportRepository.sumTransactions(WeeklyChart.startFor(today).atStartOfDay());
        List<DayTotal> payments = totals.stream()
                .filter(total -> total.isPayment() && !total.day().isBefore(firstDay)).toList();
        List<DayTotal> settled = payments.stream().filter(DayTotal::isSettled).toList();
        List<DayTotal> failed = payments.stream().filter(Predicate.not(DayTotal::isSettled)).toList();
        BigDecimal paid = inEuro(settled.stream());

        return PlatformReport.builder()
                .people(reportRepository.countPeople(firstDay.atStartOfDay()))
                .held(currencies.stream().map(this::inEuro).reduce(BigDecimal.ZERO, BigDecimal::add))
                .wallets(wallets.stream().mapToLong(Held::count).sum())
                .pockets(pockets.stream().mapToLong(Held::count).sum())
                .currencies(currencies)
                .chart(chart(totals, today))
                .payments(count(payments))
                .paid(paid)
                .categories(AnalyticsService.shares(settled.stream().collect(Collectors.groupingBy(
                        payment -> payment.category().getLabel(),
                        Collectors.reducing(BigDecimal.ZERO, this::inEuro, BigDecimal::add))), paid))
                .failed(count(failed))
                .failedShare(CountShare.partOf(count(failed), count(payments)))
                .reasons(reasons(failed))
                .plans(plans())
                .paidForPlans(inEuro(settled.stream()
                        .filter(payment -> payment.category() == TransactionCategory.SUBSCRIPTION)))
                .build();
    }

    private List<CurrencyShare> share(Map<Currency, BigDecimal> held) {
        BigDecimal everything = held.entrySet().stream()
                .map(entry -> exchangeRates.inEuro(entry.getValue(), entry.getKey()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return held.entrySet().stream()
                .map(entry -> new CurrencyShare(entry.getKey(), entry.getValue(), AnalyticsService.shareOf(
                        exchangeRates.inEuro(entry.getValue(), entry.getKey()), everything)))
                .sorted(Comparator.comparing(CurrencyShare::share).reversed()
                        .thenComparing(entry -> entry.currency().getCurrencyCode()))
                .toList();
    }

    /** What people send each other stays on the platform, and so does what they move between their own wallets. */
    private WeeklyChart chart(List<DayTotal> totals, LocalDate today) {
        List<DayTotal> crossing = totals.stream().filter(DayTotal::isSettled)
                .filter(total -> total.category() != TransactionCategory.TRANSFER && !total.category().isInternal())
                .toList();

        return WeeklyChart.upTo(today,
                (from, to) -> sum(crossing, TransactionType.DEPOSIT, from, to),
                (from, to) -> sum(crossing, TransactionType.WITHDRAWAL, from, to));
    }

    private BigDecimal sum(List<DayTotal> totals, TransactionType type, LocalDate from, LocalDate to) {
        return inEuro(totals.stream().filter(total -> total.type() == type
                && !total.day().isBefore(from) && total.day().isBefore(to)));
    }

    /** Whom a payment was for is none of the business of a report. */
    private static List<CountShare> reasons(List<DayTotal> failed) {
        Map<String, Long> reasons = failed.stream()
                .collect(Collectors.groupingBy(DayTotal::failureReason, Collectors.summingLong(DayTotal::count)));

        return reasons.entrySet().stream()
                .map(reason -> CountShare.of(Texts.reason(reason.getKey(), null), reason.getValue(), count(failed)))
                .sorted(Comparator.comparing(CountShare::count).reversed().thenComparing(CountShare::name))
                .limit(REASONS_SHOWN)
                .toList();
    }

    private List<CountShare> plans() {
        Map<SubscriptionType, Long> people = reportRepository.countPlans().stream()
                .collect(Collectors.toMap(PlanCount::plan, PlanCount::people));
        long everybody = people.values().stream().mapToLong(Long::longValue).sum();

        return Arrays.stream(SubscriptionType.values())
                .map(plan -> CountShare.of(plan.getDisplayName(), people.getOrDefault(plan, 0L), everybody))
                .toList();
    }

    private static long count(Collection<DayTotal> totals) {
        return totals.stream().mapToLong(DayTotal::count).sum();
    }

    private BigDecimal inEuro(Stream<DayTotal> totals) {
        return totals.map(this::inEuro).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    private BigDecimal inEuro(DayTotal total) {
        return total.euros().add(exchangeRates.inEuro(total.unconverted(), total.currency()));
    }

    private BigDecimal inEuro(CurrencyShare held) {
        return exchangeRates.inEuro(held.amount(), held.currency());
    }
}
