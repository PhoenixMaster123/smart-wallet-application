package app.analytics.model;

import app.transaction.model.Transaction;
import app.transaction.model.TransactionType;
import app.wallet.model.Wallet;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * What one wallet got and spent in a month.
 *
 * @param since     when whoever reads it has got the wallet, or has joined the one of somebody else
 * @param closing   what was in the wallet at the end of the month, or is in it now
 * @param movements those that succeeded, the oldest first
 */
public record MonthlyStatement(Wallet wallet, LocalDateTime since, YearMonth month, BigDecimal closing,
                               List<Transaction> movements) {

    /** What was in the wallet before the first movement. A first wallet is opened with some money in it. */
    public BigDecimal opening() {
        return closing.subtract(moneyIn()).add(moneyOut());
    }

    public BigDecimal moneyIn() {
        return total(TransactionType.DEPOSIT);
    }

    public BigDecimal moneyOut() {
        return total(TransactionType.WITHDRAWAL);
    }

    private BigDecimal total(TransactionType type) {
        return movements.stream()
                .filter(movement -> movement.getType() == type)
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What was in the wallet after each of the movements. */
    public List<BigDecimal> balances() {
        List<BigDecimal> balances = new ArrayList<>();
        BigDecimal balance = opening();
        for (Transaction movement : movements) {
            balance = movement.getType() == TransactionType.DEPOSIT
                    ? balance.add(movement.getAmount()) : balance.subtract(movement.getAmount());
            balances.add(balance);
        }
        return balances;
    }

    /** The first day of the month, or the one on which it began. */
    public LocalDate from() {
        LocalDate first = since.toLocalDate();

        return first.isAfter(month.atDay(1)) ? first : month.atDay(1);
    }

    /** The last day of the month, or today. */
    public LocalDate to() {
        LocalDate today = LocalDate.now();

        return today.isBefore(month.atEndOfMonth()) ? today : month.atEndOfMonth();
    }

    /** All that there is a statement for, the latest first. */
    public List<YearMonth> months() {
        YearMonth first = YearMonth.from(since);

        return Stream.iterate(YearMonth.now(), next -> !next.isBefore(first), next -> next.minusMonths(1)).toList();
    }
}
