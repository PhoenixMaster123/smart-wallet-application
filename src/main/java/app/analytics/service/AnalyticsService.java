package app.analytics.service;

import app.analytics.model.AmountShare;
import app.analytics.model.Dealings;
import app.analytics.model.SpendingSummary;
import app.analytics.model.WeeklyChart;
import app.exchange.service.ExchangeRates;
import app.language.Texts;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    private static final int COUNTERPARTIES_CHARTED = 5;

    private static final int OTHERS_SHOWN = 5;

    private final TransactionService transactionService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public AnalyticsService(TransactionService transactionService, ExchangeRates exchangeRates) {
        this.transactionService = transactionService;
        this.exchangeRates = exchangeRates;
    }

    /** What a transaction counts for, as the pages call it. */
    public static String categoryOf(Transaction transaction) {
        return TransactionCategory.countedFor(transaction).getLabel();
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

        // Whole days, like the activity that a category leads to
        LocalDate today = LocalDate.now();
        LocalDateTime from = days == null ? null : today.minusDays(days - 1L).atStartOfDay();
        LocalDateTime previousFrom = from == null ? null : from.minusDays(days);

        List<Transaction> current = between(settled, from, null);
        List<Transaction> previous = from == null ? List.of() : between(settled, previousFrom, from);

        BigDecimal moneyIn = total(current, TransactionType.DEPOSIT);
        BigDecimal moneyOut = total(current, TransactionType.WITHDRAWAL);
        BigDecimal previousOut = total(previous, TransactionType.WITHDRAWAL);

        List<Transaction> spent = current.stream()
                .filter(transaction -> transaction.getType() == TransactionType.WITHDRAWAL)
                .toList();

        WeeklyChart chart = WeeklyChart.upTo(today,
                (monday, next) -> total(between(settled, monday.atStartOfDay(), next.atStartOfDay()),
                        TransactionType.DEPOSIT),
                (monday, next) -> total(between(settled, monday.atStartOfDay(), next.atStartOfDay()),
                        TransactionType.WITHDRAWAL));

        return SpendingSummary.builder()
                .moneyIn(moneyIn)
                .moneyOut(moneyOut)
                .net(moneyIn.subtract(moneyOut))
                .previousOut(previousOut)
                .outChange(change(moneyOut, previousOut))
                .categories(shares(group(spent, AnalyticsService::categoryOf), moneyOut))
                .counterparties(topCounterparties(spent, username, moneyOut))
                .weeks(chart.weeks())
                .range(chart.range())
                .axis(chart.axis())
                .movements(current.size())
                .build();
    }

    /** Everything with the same person or shop, the newest first. Nothing if there is nobody on the other side. */
    public List<Transaction> getAllLike(Transaction payment, String username) {
        boolean person = isTransfer(payment);
        if (!person && payment.getCard() == null) {
            return List.of();
        }

        // A pocket can have the name of a shop, and a shop the name of a person
        String name = counterpartyOf(payment, username);
        return transactionService.getAllWith(payment.getOwner().getId(), name).stream()
                .filter(other -> person ? isTransfer(other) : other.getCard() != null)
                .filter(other -> name.equals(counterpartyOf(other, username)))
                .toList();
    }

    /**
     * The same person or shop in everything else. Empty for a payment that has nobody on the other side.
     * What somebody who shares a wallet with the user has sent to a person is between those two.
     */
    public Optional<Dealings> dealingsAround(Transaction payment, String username) {
        boolean person = isTransfer(payment);
        List<Transaction> all = person && payment.getMadeBy() != null ? List.of()
                : getAllLike(payment, username).stream()
                        .filter(other -> !person || other.getMadeBy() == null).toList();
        if (all.isEmpty()) {
            return Optional.empty();
        }
        List<Transaction> settled = settled(all);

        return Optional.of(new Dealings(counterpartyOf(payment, username), person,
                total(settled, TransactionType.WITHDRAWAL),
                total(settled, TransactionType.DEPOSIT), settled.size(),
                settled.stream().anyMatch(other -> !other.getCurrency().equals(ExchangeRates.EURO)),
                all.stream().filter(other -> !other.getId().equals(payment.getId())).limit(OTHERS_SHOWN).toList()));
    }

    private static boolean isTransfer(Transaction transaction) {
        return TransactionCategory.of(transaction) == TransactionCategory.TRANSFER;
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
                spent.merge(TransactionCategory.countedFor(transaction), inEuro(transaction), BigDecimal::add);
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

    /** What it was worth when it was made. To the cent, so the parts of a total always add up to it. */
    public BigDecimal inEuro(Transaction transaction) {
        return transaction.getEuros() != null ? transaction.getEuros()
                : exchangeRates.inEuro(transaction.getAmount(), transaction.getCurrency());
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

    /** Amounts by name as parts of a total, the largest first. */
    public static List<AmountShare> shares(Map<String, BigDecimal> totals, BigDecimal overall) {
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

    private static List<AmountShare> withRunningTotal(List<AmountShare> ranked) {
        double travelled = 0;
        for (AmountShare entry : ranked) {
            entry.setPrecedingShare(travelled);
            travelled += entry.getShare();
        }
        return ranked;
    }

    /** The part of a total, 0 to 1. */
    public static double shareOf(BigDecimal amount, BigDecimal overall) {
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
                .name(Texts.of(CATEGORY_OTHER))
                .amount(tail.stream()
                        .map(AmountShare::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .share(tail.stream().mapToDouble(AmountShare::getShare).sum())
                .build());

        return withRunningTotal(charted);
    }
}
