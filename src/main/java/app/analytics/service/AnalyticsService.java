package app.analytics.service;

import app.analytics.model.AmountShare;
import app.analytics.model.SpendingSummary;
import app.analytics.model.WeeklyTotal;
import app.exchange.service.ExchangeRates;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads a user's transactions back as a picture of where their money goes. */
@Service
public class AnalyticsService {

    public static final String CATEGORY_TRANSFERS = "Transfers";
    public static final String CATEGORY_SUBSCRIPTIONS = "Subscriptions";
    public static final String CATEGORY_TOP_UPS = "Top-ups";
    public static final String CATEGORY_OTHER = "Other";
    public static final String PLATFORM_COUNTERPARTY = "Smart Wallet";

    private static final Pattern TRANSFER_PARTIES = Pattern.compile("^Transfer (.+?) <> (.+?) \\(");
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private static final int WEEKS_CHARTED = 8;
    private static final int COUNTERPARTIES_CHARTED = 5;

    private final TransactionService transactionService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public AnalyticsService(TransactionService transactionService, ExchangeRates exchangeRates) {
        this.transactionService = transactionService;
        this.exchangeRates = exchangeRates;
    }

    /** What kind of movement a transaction is, as the pages call it. */
    public static String categoryOf(Transaction transaction) {
        return TransactionCategory.of(transaction).getLabel();
    }

    /** Who the money moved to or from. Older transactions only have it in their description. */
    public static String counterpartyOf(Transaction transaction, String username) {
        if (transaction.getCounterparty() != null) {
            return transaction.getCounterparty();
        }

        Matcher parties = TRANSFER_PARTIES.matcher(
                transaction.getDescription() == null ? "" : transaction.getDescription());

        if (!parties.find()) {
            return PLATFORM_COUNTERPARTY;
        }

        String from = parties.group(1);
        String to = parties.group(2);

        if (from.equals(username)) {
            return to;
        }
        if (to.equals(username)) {
            return from;
        }
        return transaction.getType() == TransactionType.WITHDRAWAL ? to : from;
    }

    /**
     * @param days how far back the summary reaches, or null for everything.
     *             The weekly chart always covers the last eight weeks, so the
     *             shape of the last two months stays comparable whichever
     *             window is asked for.
     */
    public SpendingSummary summarise(UUID userId, String username, Integer days) {
        List<Transaction> settled = settled(transactionService.getAllByUserId(userId));

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime from = days == null ? null : now.minusDays(days);
        LocalDateTime previousFrom = from == null ? null : from.minusDays(days);

        List<Transaction> current = between(settled, from, null);
        List<Transaction> previous = from == null ? List.of() : between(settled, previousFrom, from);

        BigDecimal moneyIn = total(current, TransactionType.DEPOSIT);
        BigDecimal moneyOut = total(current, TransactionType.WITHDRAWAL);
        BigDecimal previousOut = total(previous, TransactionType.WITHDRAWAL);

        List<Transaction> spent = current.stream()
                .filter(transaction -> transaction.getType() == TransactionType.WITHDRAWAL)
                .toList();

        List<WeeklyTotal> charted = weeks(settled, now.toLocalDate());
        BigDecimal peakIn = peakOf(charted, WeeklyTotal::getMoneyIn);
        BigDecimal range = peakIn.add(peakOf(charted, WeeklyTotal::getMoneyOut));
        boolean quiet = range.signum() == 0;

        return SpendingSummary.builder()
                .moneyIn(moneyIn)
                .moneyOut(moneyOut)
                .net(moneyIn.subtract(moneyOut))
                .previousOut(previousOut)
                .outChange(change(moneyOut, previousOut))
                .categories(shares(group(spent, AnalyticsService::categoryOf), moneyOut))
                .counterparties(topCounterparties(spent, username, moneyOut))
                .weeks(charted)
                // The chart divides by the range, so it is never zero.
                .range(quiet ? BigDecimal.ONE : range)
                .axis(quiet ? 0.5 : peakIn.doubleValue() / range.doubleValue())
                .movements(current.size())
                .build();
    }

    /** What was spent from that moment on, in euros. */
    public Map<TransactionCategory, BigDecimal> spentSince(UUID userId, LocalDateTime from) {
        return spent(transactionService.getAllSince(userId, from));
    }

    /** What had been spent since then when this payment was made, together with it. */
    public Map<TransactionCategory, BigDecimal> spentUpTo(Transaction payment, LocalDateTime from) {
        return spent(transactionService.getAllSince(payment.getOwner().getId(), from).stream()
                .filter(transaction -> !transaction.getCreatedOn().isAfter(payment.getCreatedOn()))
                .toList());
    }

    private Map<TransactionCategory, BigDecimal> spent(List<Transaction> transactions) {
        Map<TransactionCategory, BigDecimal> spent = new EnumMap<>(TransactionCategory.class);
        for (Transaction transaction : settled(transactions)) {
            if (transaction.getType() == TransactionType.WITHDRAWAL) {
                spent.merge(TransactionCategory.of(transaction), inEuro(transaction), BigDecimal::add);
            }
        }
        return spent;
    }

    /** What really came in or went out. */
    private static List<Transaction> settled(List<Transaction> transactions) {
        return transactions.stream()
                .filter(transaction -> transaction.getStatus() == TransactionStatus.SUCCEEDED)
                .filter(transaction -> !TransactionCategory.of(transaction).isInternal())
                .toList();
    }

    private List<Transaction> between(List<Transaction> transactions, LocalDateTime from, LocalDateTime to) {
        return transactions.stream()
                .filter(transaction -> from == null || !transaction.getCreatedOn().isBefore(from))
                .filter(transaction -> to == null || transaction.getCreatedOn().isBefore(to))
                .toList();
    }

    private BigDecimal total(List<Transaction> transactions, TransactionType type) {
        return transactions.stream()
                .filter(transaction -> transaction.getType() == type)
                .map(this::inEuro)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** To the cent, so the parts of a total always add up to it. */
    public BigDecimal inEuro(Transaction transaction) {
        return exchangeRates.inEuro(transaction.getAmount(), transaction.getCurrency());
    }

    private Double change(BigDecimal moneyOut, BigDecimal previousOut) {
        if (previousOut.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return moneyOut.subtract(previousOut)
                .divide(previousOut, 4, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private Map<String, BigDecimal> group(List<Transaction> transactions,
                                          Function<Transaction, String> key) {
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (Transaction transaction : transactions) {
            totals.merge(key.apply(transaction), inEuro(transaction), BigDecimal::add);
        }
        return totals;
    }

    private List<AmountShare> shares(Map<String, BigDecimal> totals, BigDecimal overall) {
        List<AmountShare> ranked = totals.entrySet().stream()
                .map(entry -> AmountShare.builder()
                        .name(entry.getKey())
                        .amount(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                        .share(shareOf(entry.getValue(), overall))
                        .build())
                .sorted(Comparator.comparing(AmountShare::getAmount).reversed())
                .collect(Collectors.toCollection(ArrayList::new));

        return withRunningTotal(ranked);
    }

    private List<AmountShare> withRunningTotal(List<AmountShare> ranked) {
        double travelled = 0;
        for (AmountShare entry : ranked) {
            entry.setPrecedingShare(travelled);
            travelled += entry.getShare();
        }
        return ranked;
    }

    private double shareOf(BigDecimal amount, BigDecimal overall) {
        if (overall.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        return amount.divide(overall, 4, RoundingMode.HALF_UP).doubleValue();
    }

    private List<AmountShare> topCounterparties(List<Transaction> spent, String username, BigDecimal moneyOut) {
        List<AmountShare> everyone =
                shares(group(spent, transaction -> counterpartyOf(transaction, username)), moneyOut);

        if (everyone.size() <= COUNTERPARTIES_CHARTED) {
            return everyone;
        }

        // Past the fifth slice a donut stops saying anything, so the tail is one.
        List<AmountShare> charted = new ArrayList<>(everyone.subList(0, COUNTERPARTIES_CHARTED));
        List<AmountShare> tail = everyone.subList(COUNTERPARTIES_CHARTED, everyone.size());

        charted.add(AmountShare.builder()
                .name(CATEGORY_OTHER)
                .amount(tail.stream()
                        .map(AmountShare::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .share(tail.stream().mapToDouble(AmountShare::getShare).sum())
                .build());

        return withRunningTotal(charted);
    }

    private BigDecimal peakOf(List<WeeklyTotal> weeks, Function<WeeklyTotal, BigDecimal> side) {
        return weeks.stream()
                .map(side)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);
    }

    private List<WeeklyTotal> weeks(List<Transaction> settled, LocalDate today) {
        LocalDate thisWeek = today.with(DayOfWeek.MONDAY);
        List<WeeklyTotal> weeks = new ArrayList<>();

        for (int back = WEEKS_CHARTED - 1; back >= 0; back--) {
            LocalDate start = thisWeek.minusWeeks(back);
            List<Transaction> rows = between(settled, start.atStartOfDay(), start.plusWeeks(1).atStartOfDay());

            weeks.add(WeeklyTotal.builder()
                    .label(start.format(WEEK_LABEL))
                    .moneyIn(total(rows, TransactionType.DEPOSIT))
                    .moneyOut(total(rows, TransactionType.WITHDRAWAL))
                    .build());
        }

        return weeks;
    }
}
