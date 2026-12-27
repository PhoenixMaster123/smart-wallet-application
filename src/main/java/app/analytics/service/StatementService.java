package app.analytics.service;

import app.analytics.model.MonthlyStatement;
import app.transaction.repository.TransactionRepository;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.UUID;

/** Writes down what one wallet got and spent in a month. */
@Service
public class StatementService {

    private final WalletService walletService;
    private final TransactionRepository transactionRepository;

    @Autowired
    public StatementService(WalletService walletService, TransactionRepository transactionRepository) {
        this.walletService = walletService;
        this.transactionRepository = transactionRepository;
    }

    /**
     * Only the balance of today is stored, so the one at the end of a month is that without what moved later.
     *
     * @param month one that they have not had the wallet in is replaced by the nearest that they have
     */
    @Transactional(readOnly = true)
    public MonthlyStatement getFor(User user, UUID walletId, YearMonth month) {

        Wallet wallet = walletService.getOwn(user, walletId);
        LocalDateTime since = wallet.getSince(user.getId());
        YearMonth seen = seenSince(since, month);
        LocalDateTime first = seen.atDay(1).atStartOfDay();
        // They may have been in a shared wallet before, and left it for a while
        LocalDateTime from = wallet.isShared() && since.isAfter(first) ? since : first;
        LocalDateTime next = seen.plusMonths(1).atDay(1).atStartOfDay();
        String id = walletId.toString();

        BigDecimal later = transactionRepository.sumSettledSince(user.getId(), id, next);

        return new MonthlyStatement(wallet, since, seen, wallet.getBalance().subtract(later),
                transactionRepository.findSettled(user.getId(), id, from, next));
    }

    private static YearMonth seenSince(LocalDateTime since, YearMonth month) {
        YearMonth first = YearMonth.from(since);
        YearMonth last = YearMonth.now();

        if (month.isAfter(last)) {
            return last;
        }
        return month.isBefore(first) ? first : month;
    }
}
