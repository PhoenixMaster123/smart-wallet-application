package app.card.service;

import app.card.model.Card;
import app.card.model.CardStatus;
import app.card.model.Shop;
import app.card.repository.BlockedShopRepository;
import app.card.repository.CardRepository;
import app.card.repository.RecurringPaymentRepository;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.language.Texts;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.transaction.model.CardUsed;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.CardRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CardService {

    private static final String FROZEN_CARD_FAILURE_REASON = "Card is frozen";
    private static final String USED_CARD_FAILURE_REASON = "Card was already used";
    private static final String BLOCKED_SHOP_FAILURE_REASON = "Shop is blocked";
    private static final String MONTHLY_LIMIT_FAILURE_REASON = "Over the monthly limit";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final CardRepository cardRepository;
    private final RecurringPaymentRepository recurringRepository;
    private final BlockedShopRepository blockedShopRepository;
    private final WalletService walletService;
    private final TransactionService transactionService;
    private final PocketService pocketService;

    @Autowired
    public CardService(CardRepository cardRepository, RecurringPaymentRepository recurringRepository,
                       BlockedShopRepository blockedShopRepository, WalletService walletService,
                       TransactionService transactionService, PocketService pocketService) {
        this.cardRepository = cardRepository;
        this.recurringRepository = recurringRepository;
        this.blockedShopRepository = blockedShopRepository;
        this.walletService = walletService;
        this.transactionService = transactionService;
        this.pocketService = pocketService;
    }

    /** In the order they were created, with the ones that are used up at the end. */
    public List<Card> getAll(UUID ownerId) {
        return cardRepository.findAllByOwnerIdOrderByCreatedOn(ownerId).stream()
                .sorted(Comparator.comparing(card -> card.getStatus() == CardStatus.USED))
                .toList();
    }

    /** What each card has paid since the first of the month. Cards that have not paid anything are missing. */
    public Map<UUID, BigDecimal> getSpentThisMonth(UUID ownerId) {
        LocalDateTime firstOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();

        return transactionService.getPaidByCard(ownerId, firstOfMonth);
    }

    /** Used cards leave their place to new ones. */
    public boolean canCreate(User user) {
        return cardRepository.countByOwnerIdAndStatusNot(user.getId(), CardStatus.USED)
                < user.getPlan().getCardLimit();
    }

    @Transactional
    public Card create(User user, CardRequest request) {

        // Counted after the lock, so two requests at the same moment cannot both take the last free place
        walletService.lockAllOf(user);
        Wallet wallet = walletService.getOwn(user, request.getWallet());

        walletService.requireActive(wallet, "wallet");
        if (!canCreate(user)) {
            throw new RejectedException("name", "Your %s plan includes %s. Switch to a larger plan to create more.",
                    user.getPlan().getDisplayName(),
                    Texts.count(user.getPlan().getCardLimit(), "%d card", "%d cards"));
        }

        return cardRepository.save(Card.builder()
                .owner(user)
                .wallet(wallet)
                .name(request.getName().strip())
                .lastFour("%04d".formatted(RANDOM.nextInt(10_000)))
                .colour(request.getColour())
                .status(CardStatus.ACTIVE)
                .singleUse(request.isSingleUse())
                .createdOn(LocalDateTime.now())
                .build());
    }

    @Transactional
    public Card setFrozen(User user, UUID cardId, boolean frozen) {

        Card card = lockOwn(user, cardId);

        if (card.getStatus() == CardStatus.USED) {
            throw new RejectedException("frozen", "%s was already used.", card.getName());
        }
        card.setStatus(frozen ? CardStatus.FROZEN : CardStatus.ACTIVE);

        return cardRepository.save(card);
    }

    /** @param limit in the currency of the card's wallet, or null for none */
    @Transactional
    public Card setLimit(User user, UUID cardId, BigDecimal limit) {

        Card card = lockOwn(user, cardId);
        card.setMonthlyLimit(limit);

        return cardRepository.save(card);
    }

    /** Shops that charge it regularly get nothing more. */
    @Transactional
    public Card delete(User user, UUID cardId) {

        Card card = lockOwn(user, cardId);
        delete(card);

        return card;
    }

    private void delete(Card card) {
        recurringRepository.deleteAll(recurringRepository.lockAllByCardId(card.getId()));
        cardRepository.delete(card);
    }

    /** For somebody who leaves a wallet that they have shared. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteAllFor(UUID ownerId, UUID walletId) {
        cardRepository.findIdsFor(walletId, ownerId)
                .forEach(id -> cardRepository.lockById(id).ifPresent(this::delete));
    }

    /** For somebody who leaves. Payments keep the name of the card they were made with. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteAllOf(UUID ownerId) {

        List<Card> cards = cardRepository.lockAllByOwnerId(ownerId);
        recurringRepository.deleteAll(recurringRepository.lockAllByOwnerId(ownerId));
        blockedShopRepository.deleteAllByOwnerId(ownerId);

        cardRepository.deleteAll(cards);
    }

    /** Pays from the wallet of the card, rounded up if a pocket collects the change, or records why it declined. */
    @Transactional
    public Transaction pay(User user, UUID cardId, Shop shop, BigDecimal amount) {

        // Two payments at the same moment would otherwise both find the limit, or a single-use card, untouched
        Card card = lockOwn(user, cardId);

        Purpose purpose = Purpose.builder()
                .description("Card payment at %s".formatted(shop.getDisplayName()))
                .category(shop.getCategory())
                .counterparty(shop.getDisplayName())
                .card(new CardUsed(card.getId(), card.getName(), card.getLastFour()))
                .build();

        String reason = reasonToDecline(card, shop, amount);
        if (reason != null) {
            return walletService.decline(user, card.getWallet().getId(), amount, purpose, reason);
        }

        // Before the wallet, like every move between the two
        Optional<Pocket> pocket = pocketService.lockForRoundUps(card.getWallet());
        // A shop can also charge a card when nobody is there
        Transaction payment = walletService.chargeUnattended(user, card.getWallet().getId(), amount, purpose);

        if (payment.getStatus() == TransactionStatus.SUCCEEDED) {
            pocket.ifPresent(into -> pocketService.roundUp(payment, into));

            if (card.isSingleUse()) {
                card.setStatus(CardStatus.USED);
                cardRepository.save(card);
            }
        }

        return payment;
    }

    private String reasonToDecline(Card card, Shop shop, BigDecimal amount) {
        if (card.getStatus() == CardStatus.USED) {
            return USED_CARD_FAILURE_REASON;
        }
        if (card.getStatus() == CardStatus.FROZEN) {
            return FROZEN_CARD_FAILURE_REASON;
        }
        if (blockedShopRepository.existsByOwnerIdAndShop(card.getOwner().getId(), shop)) {
            return BLOCKED_SHOP_FAILURE_REASON;
        }
        if (card.getMonthlyLimit() == null) {
            return null;
        }

        BigDecimal spent = getSpentThisMonth(card.getOwner().getId()).getOrDefault(card.getId(), BigDecimal.ZERO);

        return spent.add(amount).compareTo(card.getMonthlyLimit()) > 0 ? MONTHLY_LIMIT_FAILURE_REASON : null;
    }

    private Card lockOwn(User user, UUID cardId) {
        return cardRepository.lockByIdAndOwnerId(cardId, user.getId())
                .orElseThrow(() -> new NotFoundException("Card by id " + cardId + " not found"));
    }
}
