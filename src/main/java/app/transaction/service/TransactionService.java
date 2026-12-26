package app.transaction.service;

import app.event.TransactionRecorded;
import app.exception.NotFoundException;
import app.exchange.service.ExchangeRates;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.repository.CategoryRuleRepository;
import app.transaction.repository.PaidByCard;
import app.transaction.repository.TransactionRepository;
import app.transaction.repository.TransactionSearch;
import app.user.model.User;
import app.web.dto.TransactionFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TransactionService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdOn", "id");

    private final TransactionRepository transactionRepository;
    private final CategoryRuleRepository ruleRepository;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public TransactionService(TransactionRepository transactionRepository, CategoryRuleRepository ruleRepository,
                              ExchangeRates exchangeRates, ApplicationEventPublisher eventPublisher) {
        this.transactionRepository = transactionRepository;
        this.ruleRepository = ruleRepository;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    public Transaction createNewTransaction(User owner, String sender, String receiver, BigDecimal amount,
                                            BigDecimal balanceLeft, Currency currency, TransactionType type,
                                            TransactionStatus status, Purpose purpose,
                                            String failureReason) {

        Transaction transaction = Transaction.builder()
                .owner(owner)
                .sender(sender)
                .receiver(receiver)
                .amount(amount)
                .balanceLeft(balanceLeft)
                .currency(currency)
                .euros(exchangeRates.inEuro(amount, currency))
                .type(type)
                .status(status)
                .description(purpose.description())
                .category(purpose.category())
                .counterparty(purpose.counterparty())
                .note(purpose.note())
                .conversion(purpose.conversion())
                .failureReason(failureReason)
                .createdOn(LocalDateTime.now())
                .build();

        return upsert(transaction);
    }

    public Transaction upsert(Transaction transaction) {

        if (transaction.getId() == null) {
            followRule(transaction);
        }
        Transaction stored = transactionRepository.save(transaction);
        eventPublisher.publishEvent(new TransactionRecorded(stored.getId()));

        return stored;
    }

    /** Its owner may have decided what everything paid to that person or at that shop counts for. */
    private void followRule(Transaction payment) {

        boolean person = payment.getCategory() == TransactionCategory.TRANSFER;

        if (payment.getType() == TransactionType.WITHDRAWAL && payment.getCounterparty() != null
                && (person || payment.getCard() != null)) {
            ruleRepository.findByOwnerIdAndPersonAndName(
                            payment.getOwner().getId(), person, payment.getCounterparty())
                    .ifPresent(rule -> payment.setChosenCategory(rule.getCategory()));
        }
    }

    public Transaction getById(UUID id) {
        return transactionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Transaction by id " + id + " not found"));
    }

    /** Fails the same way for a transaction of somebody else as for none at all. */
    public Transaction getOwnById(UUID id, UUID ownerId) {
        return transactionRepository.findById(id)
                .filter(transaction -> transaction.getOwner().getId().equals(ownerId))
                .orElseThrow(() -> new NotFoundException("Transaction by id " + id + " not found"));
    }

    /** The change of a card payment, if some of it was put into a pocket. */
    public Optional<Transaction> getRoundUpOf(Transaction payment) {
        return transactionRepository.findByOwnerIdAndRoundUpOf(payment.getOwner().getId(), payment.getId());
    }

    public List<Transaction> getAllByUserId(UUID userId) {
        return transactionRepository.findAllByOwnerId(userId);
    }

    /** Everything from that moment on. */
    public List<Transaction> getAllSince(UUID userId, LocalDateTime from) {
        return transactionRepository.findAllByOwnerIdAndCreatedOnGreaterThanEqual(userId, from);
    }

    /** The newest first, no more than {@code count} of them. */
    public List<Transaction> getLatestByUserId(UUID userId, int count) {
        return transactionRepository.findByOwnerIdOrderByCreatedOnDesc(userId, Limit.of(count));
    }

    /** With one person or shop, the newest first. Some that do not say who it was are among them. */
    public List<Transaction> getAllWith(UUID userId, String name) {
        return transactionRepository.findAllWith(userId, name);
    }

    /** What was paid with any of the user's cards, the newest first. */
    public List<Transaction> getLatestByCard(UUID userId, int count) {
        return transactionRepository.findLatestByCard(userId, Limit.of(count));
    }

    /** One page of the user's transactions that match, the newest first. */
    public Page<Transaction> search(UUID userId, TransactionFilter filter, int page, int size) {
        return transactionRepository.findAll(
                TransactionSearch.of(userId, filter, LocalDate.now()), PageRequest.of(page, size, NEWEST_FIRST));
    }

    /** All of them, the newest first. */
    public List<Transaction> searchAll(UUID userId, TransactionFilter filter) {
        return transactionRepository.findAll(TransactionSearch.of(userId, filter, LocalDate.now()), NEWEST_FIRST);
    }

    /** What the user has paid with each card since then. Cards that have not paid anything are missing. */
    public Map<UUID, BigDecimal> getPaidByCard(UUID userId, LocalDateTime since) {
        return transactionRepository.sumByCard(userId, since).stream()
                .collect(Collectors.toMap(PaidByCard::card, PaidByCard::total));
    }

    public List<Transaction> getLatestByWallet(UUID userId, UUID walletId, int count) {
        return transactionRepository.findLatestByWallet(userId, walletId.toString(), Limit.of(count));
    }
}
