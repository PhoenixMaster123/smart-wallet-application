package app.card.service;

import app.card.model.DuePayment;
import app.card.model.RecurringPayment;
import app.card.model.Shop;
import app.card.repository.CardRepository;
import app.card.repository.RecurringPaymentRepository;
import app.event.ShopCharged;
import app.exception.NotFoundException;
import app.schedule.model.Frequency;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.user.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Shops that charge a card again and again. No real shop is connected, so this also plays the part of the shop.
 * Whoever changes a contract locks its card first, so there is never more than one of them.
 */
@Service
public class RecurringPaymentService {

    private final RecurringPaymentRepository recurringRepository;
    private final CardRepository cardRepository;
    private final CardService cardService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public RecurringPaymentService(RecurringPaymentRepository recurringRepository, CardRepository cardRepository,
                                   CardService cardService, ApplicationEventPublisher eventPublisher) {
        this.recurringRepository = recurringRepository;
        this.cardRepository = cardRepository;
        this.cardService = cardService;
        this.eventPublisher = eventPublisher;
    }

    public List<RecurringPayment> getAll(UUID ownerId) {
        return recurringRepository.findAllOf(ownerId);
    }

    public List<RecurringPayment> getAllAt(UUID ownerId, Shop shop) {
        return recurringRepository.findAllByOwnerIdAndShopOrderByNextDate(ownerId, shop);
    }

    /** If it is to repeat and goes through, the shop charges the card by itself from then on. */
    @Transactional
    public Transaction pay(User user, UUID cardId, Shop shop, BigDecimal amount, Frequency frequency) {

        Transaction payment = cardService.pay(user, cardId, shop, amount);

        if (frequency != Frequency.ONCE && payment.getStatus() == TransactionStatus.SUCCEEDED) {
            LocalDate today = LocalDate.now();
            recurringRepository.save(RecurringPayment.builder()
                    .owner(user)
                    .card(cardRepository.getReferenceById(cardId))
                    .shop(shop)
                    .amount(amount)
                    .frequency(frequency)
                    .firstDay(today)
                    .nextDate(frequency.after(today, today))
                    .lastPayment(payment)
                    .createdOn(LocalDateTime.now())
                    .build());
        }

        return payment;
    }

    /** Only the shop could do that if it was a real one. */
    @Transactional
    public RecurringPayment end(User user, UUID id) {

        recurringRepository.findCardIdOf(id, user.getId()).ifPresent(cardRepository::lockById);
        // Asked again, because the card may just have been deleted and the contract with it
        RecurringPayment recurring = recurringRepository.lockByIdAndOwnerId(id, user.getId())
                .orElseThrow(() -> new NotFoundException("Recurring payment by id " + id + " not found"));
        recurringRepository.delete(recurring);

        return recurring;
    }

    public List<DuePayment> findDue(LocalDate today) {
        return recurringRepository.findDue(today);
    }

    /**
     * Charges the card for the next date if that has come. Each date counts once: the contract moves on to its next
     * one in the same transaction as the money, also if the card declines.
     *
     * @return whether there was anything to pay, so there may be another date that has passed
     */
    @Transactional
    public boolean payNext(DuePayment due, LocalDate today) {

        cardRepository.lockById(due.cardId());
        RecurringPayment recurring = recurringRepository.findById(due.id()).orElse(null);

        if (recurring == null || !recurring.isDue(today)) {
            return false;
        }

        Transaction payment = cardService.pay(recurring.getOwner(), due.cardId(),
                recurring.getShop(), recurring.getAmount());
        // If it was declined, that is said for every card payment
        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            eventPublisher.publishEvent(new ShopCharged(payment.getId(), recurring.getFrequency()));
        }

        recurring.setLastPayment(payment);
        recurring.setNextDate(recurring.getFrequency().after(recurring.getFirstDay(), recurring.getNextDate()));
        recurringRepository.save(recurring);

        return true;
    }
}
