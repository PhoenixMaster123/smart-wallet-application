package app.exchange.service;

import app.event.OrderedExchangeMade;
import app.exception.RejectedException;
import app.exchange.model.ExchangeOrder;
import app.exchange.repository.ExchangeOrderRepository;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ExchangeOrderRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Exchanges money by itself when the rate is good enough. An order is always locked before its wallets. */
@Service
public class ExchangeOrderService {

    private static final int LIMIT = 10;

    private final ExchangeOrderRepository orderRepository;
    private final ExchangeService exchangeService;
    private final ExchangeRates exchangeRates;
    private final WalletService walletService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public ExchangeOrderService(ExchangeOrderRepository orderRepository, ExchangeService exchangeService,
                                ExchangeRates exchangeRates, WalletService walletService,
                                ApplicationEventPublisher eventPublisher) {
        this.orderRepository = orderRepository;
        this.exchangeService = exchangeService;
        this.exchangeRates = exchangeRates;
        this.walletService = walletService;
        this.eventPublisher = eventPublisher;
    }

    /** The newest first. */
    public List<ExchangeOrder> getWaiting(UUID userId) {
        return orderRepository.findAllByOwnerIdOrderByCreatedOnDesc(userId);
    }

    /** Whether the money is there does not matter yet. It is checked when the rate is good enough. */
    @Transactional
    public ExchangeOrder create(User user, ExchangeOrderRequest form) {

        // What waits already is read after that, so a form that is sent twice at once does not count twice
        walletService.lockAllOf(user);
        Wallet from = walletService.getOwn(user, form.getFrom());
        Wallet to = walletService.getOwn(user, form.getTo());

        if (from.getCurrency().equals(to.getCurrency())) {
            throw new RejectedException("Choose two wallets with different currencies.");
        }
        walletService.requireActive(from, null);
        walletService.requireActive(to, null);
        requireBetter(form.getRate(), exchangeRates.rate(from.getCurrency(), to.getCurrency()), from);

        if (exchangeService.quote(user.getPlan(), form.getAmount(), from.getCurrency(), to.getCurrency())
                .received().signum() == 0) {
            throw new RejectedException("amount", "This is too little to exchange");
        }

        ExchangeOrder order = ExchangeOrder.builder()
                .owner(user)
                .fromWallet(from)
                .toWallet(to)
                .amount(form.getAmount())
                .target(form.getRate())
                .createdOn(LocalDateTime.now())
                .build();

        List<ExchangeOrder> waiting = getWaiting(user.getId());
        if (waiting.stream().anyMatch(order::isLike)) {
            throw new RejectedException("rate", "This exchange is waiting already");
        }
        if (waiting.size() >= LIMIT) {
            throw new RejectedException(
                    "rate", "%d exchanges are waiting already. Cancel one of them first.", LIMIT);
        }

        return orderRepository.save(order);
    }

    /** A rate that is there, or that looks like it: the page shows fewer digits than there are. */
    private static void requireBetter(BigDecimal wanted, BigDecimal now, Wallet from) {
        if (wanted.compareTo(now.max(ExchangeRates.shorten(now))) <= 0) {
            throw new RejectedException(
                    "rate", "1 %s buys that much already. You can exchange it now.", from.getCurrency());
        }
    }

    @Transactional
    public ExchangeOrder cancel(User user, UUID orderId) {

        ExchangeOrder order = orderRepository.findWithLockByIdAndOwnerId(orderId, user.getId())
                .orElseThrow(() -> new RejectedException(
                        "This exchange is not waiting any more. Your activity shows whether it was made."));
        orderRepository.delete(order);

        return order;
    }

    /** For somebody who leaves. The second step finds what was ordered after their transaction had begun. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelAllOf(UUID userId) {
        cancelAll(orderRepository.findIdsOf(userId));
        orderRepository.deleteAll(orderRepository.lockAllByOwnerId(userId));
    }

    /** For somebody who leaves a wallet that they have shared. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelAllWith(UUID userId, UUID walletId) {
        cancelAll(orderRepository.findIdsWith(walletId, userId));
    }

    /**
     * Locks each order by its key, as whoever makes the exchange does. Found by their owner, MySQL would lock them the
     * other way round, and the two could wait for each other.
     */
    private void cancelAll(List<UUID> orderIds) {
        orderIds.forEach(id -> orderRepository.findWithLockById(id).ifPresent(orderRepository::delete));
    }

    /** Those whose rate is good enough now. Who has waited longest gets the money that is there. */
    public List<UUID> getReached() {
        return orderRepository.findAllByOrderByCreatedOn().stream()
                .filter(this::isReached).map(ExchangeOrder::getId).toList();
    }

    /**
     * Exchanges the money, or records why that is not possible. The order is over either way, in the same
     * transaction, so nothing is exchanged twice.
     */
    @Transactional
    public void carryOut(UUID orderId) {
        orderRepository.findWithLockById(orderId).filter(this::isReached).ifPresent(order -> {
            Transaction payment = exchangeService.exchangeUnattended(order.getOwner(), order.getFromWallet().getId(),
                    order.getToWallet().getId(), order.getAmount());
            orderRepository.delete(order);
            eventPublisher.publishEvent(new OrderedExchangeMade(payment.getId()));
        });
    }

    private boolean isReached(ExchangeOrder order) {
        return order.isReachedAt(exchangeRates.rate(
                order.getFromWallet().getCurrency(), order.getToWallet().getCurrency()));
    }
}
