package app.exchange.service;

import app.exception.RejectedException;
import app.exchange.model.Quote;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Conversion;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ExchangeRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.List;

/** Moves money between two wallets of the same person. */
@Service
public class ExchangeService {

    private static final BigDecimal NO_FEE = new BigDecimal("0.00");

    private final WalletService walletService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public ExchangeService(WalletService walletService, ExchangeRates exchangeRates) {
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
    }

    public Quote quote(SubscriptionType plan, BigDecimal amount, Currency from, Currency to) {

        BigDecimal fee = from.equals(to)
                ? NO_FEE : amount.multiply(plan.getExchangeFee()).setScale(2, RoundingMode.HALF_UP);

        return new Quote(amount, from, to, fee, exchangeRates.rate(from, to),
                exchangeRates.convert(amount.subtract(fee), from, to));
    }

    /** Only goes through if exactly what the user was shown arrives. */
    @Transactional
    public Transaction exchange(User user, ExchangeRequest request) {

        if (request.getFrom().equals(request.getTo())) {
            throw new RejectedException("to", "Choose two different wallets");
        }

        List<Wallet> wallets = walletService.lockOwn(user, request.getFrom(), request.getTo());
        Wallet from = wallets.get(0);
        Wallet to = wallets.get(1);
        requireActive(from, "from");
        requireActive(to, "to");

        if (!walletService.hasSufficientFunds(from, request.getAmount())) {
            throw new RejectedException("amount", "There is not that much in %s".formatted(from.getNickname()));
        }

        Quote quote = quote(user.getPlan(), request.getAmount(), from.getCurrency(), to.getCurrency());

        if (quote.received().signum() == 0) {
            throw new RejectedException("amount", "This is too little to exchange");
        }
        if (request.getQuoted() == null || request.getQuoted().compareTo(quote.received()) != 0) {
            throw new RejectedException("quoted", "Check the rate and the fee, then confirm.");
        }

        Transaction paid = walletService.charge(user, from.getId(), quote.amount(),
                purpose(quote, to, quote.received(), quote.to()));
        walletService.credit(to.getId(), quote.received(), purpose(quote, from, quote.amount(), quote.from()));

        return paid;
    }

    private void requireActive(Wallet wallet, String field) {
        if (!walletService.isActiveWallet(wallet)) {
            throw new RejectedException(field, "%s is frozen. Unfreeze it first.".formatted(wallet.getNickname()));
        }
    }

    /** One side of the exchange, with what happened on the other one. */
    private static Purpose purpose(Quote quote, Wallet other, BigDecimal otherAmount, Currency otherCurrency) {
        return Purpose.builder()
                .description("%s %s %s to %s %s".formatted(quote.isConverted() ? "Exchange" : "Move",
                        quote.amount().toPlainString(), quote.from(), quote.received().toPlainString(), quote.to()))
                .category(quote.isConverted() ? TransactionCategory.EXCHANGE : TransactionCategory.OWN_WALLETS)
                .counterparty(other.getNickname())
                .conversion(quote.isConverted()
                        ? new Conversion(otherAmount, otherCurrency, quote.rate(), quote.fee()) : null)
                .build();
    }
}
