package app.wallet.service;

import app.event.SuccessfulChargeEvent;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.utils.WalletUtils;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import app.wallet.repository.WalletRepository;
import app.web.dto.TransferRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class WalletService {

    private static final String SMART_WALLET_IDENTIFIER = "SMART WALLET PLATFORM";
    private static final String INACTIVE_WALLET_FAILURE_REASON = "Inactive wallet";
    private static final String INSUFFICIENT_FUNDS_FAILURE_REASON = "Not enough funds";
    private static final String TRANSFER_DESCRIPTION_FORMAT = "Transfer %s <> %s (%.2f EUR)";
    private static final String TOP_UP_DESCRIPTION_FORMAT = "Top-up %s EUR";
    private static final String WALLET_NOT_OWNED_BY_USER_FAILURE_REASON = "Wallet not owned by user";

    private static final BigDecimal INITIAL_WALLET_BALANCE = new BigDecimal("20.00");
    private static final Currency DEFAULT_WALLET_CURRENCY = Currency.getInstance("EUR");

    private static final String FIRST_WALLET_NICKNAME = "Vault Zero";


    private final WalletRepository walletRepository;
    private final TransactionService transactionService;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;

    @Autowired
    public WalletService(WalletRepository walletRepository, TransactionService transactionService,
                         ApplicationEventPublisher eventPublisher, EntityManager entityManager) {
        this.walletRepository = walletRepository;
        this.transactionService = transactionService;
        this.eventPublisher = eventPublisher;
        this.entityManager = entityManager;
    }

    @Transactional
    public Transaction withdrawal(User user, UUID walletId, BigDecimal amount, String description) {
        return charge(user, walletId, amount, Purpose.of(description));
    }

    private Transaction charge(User user, UUID walletId, BigDecimal amount, Purpose purpose) {

        Wallet wallet = lock(getById(walletId));

        Transaction transaction = Transaction.builder()
                .owner(user)
                .sender(wallet.getId().toString())
                .receiver(SMART_WALLET_IDENTIFIER)
                .amount(amount)
                .currency(wallet.getCurrency())
                .type(TransactionType.WITHDRAWAL)
                .description(purpose.description())
                .category(purpose.category())
                .counterparty(purpose.counterparty())
                .note(purpose.note())
                .createdOn(LocalDateTime.now())
                .build();

        // Ownership is checked first: who the wallet belongs to decides whether the
        // caller may see anything about it at all, before its balance leaks a reason.
        if (!isWalletOwnedByUser(user, wallet)) {
            transaction.setFailureReason(WALLET_NOT_OWNED_BY_USER_FAILURE_REASON);
            transaction.setStatus(TransactionStatus.FAILED);
        } else if (!isActiveWallet(wallet)) {
            transaction.setFailureReason(INACTIVE_WALLET_FAILURE_REASON);
            transaction.setStatus(TransactionStatus.FAILED);
        } else if (!hasSufficientFunds(wallet, amount)) {
            transaction.setFailureReason(INSUFFICIENT_FUNDS_FAILURE_REASON);
            transaction.setStatus(TransactionStatus.FAILED);
        } else {
            transaction.setStatus(TransactionStatus.SUCCEEDED);
            wallet.setBalance(wallet.getBalance().subtract(amount));
            wallet.setUpdatedOn(LocalDateTime.now());
            walletRepository.save(wallet);

            SuccessfulChargeEvent event = SuccessfulChargeEvent.builder()
                    .userId(user.getId())
                    .walletId(walletId)
                    .amount(amount)
                    .email(user.getEmail())
                    .createdOn(LocalDateTime.now())
                    .build();
            eventPublisher.publishEvent(event);
        }

        transaction.setBalanceLeft(wallet.getBalance());

        return transactionService.upsert(transaction);
    }

    public boolean isWalletOwnedByUser(User user, Wallet wallet) {
        return wallet.getOwner().getId().equals(user.getId());
    }

    public boolean isActiveWallet(Wallet wallet) {
        return wallet.getStatus() == WalletStatus.ACTIVE;
    }

    public boolean hasSufficientFunds(Wallet wallet, BigDecimal amount) {
        return wallet.getBalance().compareTo(amount) >= 0;
    }

    @Transactional
    public Transaction deposit(UUID walletId, BigDecimal topUpAmount, String description) {
        return credit(walletId, topUpAmount, Purpose.of(description));
    }

    private Transaction credit(UUID walletId, BigDecimal amount, Purpose purpose) {

        Wallet wallet = lock(getById(walletId));

        if (wallet.getStatus() == WalletStatus.INACTIVE) {

            return transactionService.createNewTransaction(
                    wallet.getOwner(),
                    SMART_WALLET_IDENTIFIER,
                    wallet.getId().toString(),
                    amount,
                    wallet.getBalance(),
                    wallet.getCurrency(),
                    TransactionType.DEPOSIT,
                    TransactionStatus.FAILED,
                    purpose,
                    INACTIVE_WALLET_FAILURE_REASON
                    );
        }

        wallet.setBalance(wallet.getBalance().add(amount));
        wallet.setUpdatedOn(LocalDateTime.now());
        walletRepository.save(wallet);

        return transactionService.createNewTransaction(
                wallet.getOwner(),
                SMART_WALLET_IDENTIFIER,
                wallet.getId().toString(),
                amount,
                wallet.getBalance(),
                wallet.getCurrency(),
                TransactionType.DEPOSIT,
                TransactionStatus.SUCCEEDED,
                purpose,
                null
        );
    }

    public Wallet createDefaultWallet(User user) {

        Wallet wallet = Wallet.builder()
                .owner(user)
                .status(WalletStatus.ACTIVE)
                .nickname(FIRST_WALLET_NICKNAME)
                .balance(INITIAL_WALLET_BALANCE)
                .currency(DEFAULT_WALLET_CURRENCY)
                .createdOn(LocalDateTime.now())
                .updatedOn(LocalDateTime.now())
                .main(true)
                .build();

        return walletRepository.save(wallet);
    }

    /** Opens another, empty wallet if the plan still allows one. */
    @Transactional
    public Wallet open(User user, String nickname) {

        // Counted after the lock, so two requests at the same moment cannot both take the last free place
        walletRepository.lockAllByOwnerId(user.getId());
        int count = walletRepository.countByOwnerId(user.getId());

        if (!WalletUtils.isEligibleToUnlockNewWallet(user.getPlan(), count)) {
            throw new RejectedException("nickname", "Your %s plan includes %s. Switch to a larger plan to open more."
                    .formatted(user.getPlan().getDisplayName(), user.getPlan().getWalletLimitLabel()));
        }

        Wallet wallet = Wallet.builder()
                .owner(user)
                .status(WalletStatus.ACTIVE)
                .nickname(nickname)
                .balance(BigDecimal.ZERO.setScale(2))
                .currency(DEFAULT_WALLET_CURRENCY)
                .createdOn(LocalDateTime.now())
                .updatedOn(LocalDateTime.now())
                .main(false)
                .build();

        return walletRepository.save(wallet);
    }

    /** Adds money to one of the user's own wallets. */
    @Transactional
    public Wallet topUp(User user, UUID walletId, BigDecimal amount) {

        Wallet wallet = lock(getOwn(user, walletId));

        if (!isActiveWallet(wallet)) {
            throw new RejectedException("amount", "%s is frozen. Unfreeze it before you add money."
                    .formatted(wallet.getNickname()));
        }

        credit(wallet.getId(), amount, Purpose.builder()
                .description(TOP_UP_DESCRIPTION_FORMAT.formatted(amount.setScale(2)))
                .category(TransactionCategory.TOP_UP)
                .build());

        return wallet;
    }

    @Transactional
    public Wallet rename(User user, UUID walletId, String nickname) {

        Wallet wallet = lock(getOwn(user, walletId));
        wallet.setNickname(nickname);
        wallet.setUpdatedOn(LocalDateTime.now());

        return walletRepository.save(wallet);
    }

    /** A frozen wallet keeps its money but can neither send nor receive any. */
    @Transactional
    public Wallet setFrozen(User user, UUID walletId, boolean frozen) {

        Wallet wallet = lock(getOwn(user, walletId));
        wallet.setStatus(frozen ? WalletStatus.INACTIVE : WalletStatus.ACTIVE);
        wallet.setUpdatedOn(LocalDateTime.now());

        return walletRepository.save(wallet);
    }

    /** Money from other users arrives in the main wallet, so there is always exactly one. */
    @Transactional
    public Wallet makeMain(User user, UUID walletId) {

        List<Wallet> wallets = walletRepository.lockAllByOwnerId(user.getId());
        Wallet chosen = wallets.stream()
                .filter(wallet -> wallet.getId().equals(walletId))
                .findFirst()
                .orElseThrow(() -> notFound(walletId));

        if (!isActiveWallet(chosen)) {
            throw new RejectedException("main", "Unfreeze %s before you make it your main wallet."
                    .formatted(chosen.getNickname()));
        }

        wallets.forEach(wallet -> wallet.setMain(wallet == chosen));
        walletRepository.saveAll(wallets);

        return chosen;
    }

    private Wallet getById(UUID walletId) {
        return walletRepository.findById(walletId)
                .orElseThrow(() -> notFound(walletId));
    }

    private Wallet getOwn(User user, UUID walletId) {
        return walletRepository.findById(walletId)
                .filter(wallet -> isWalletOwnedByUser(user, wallet))
                .orElseThrow(() -> notFound(walletId));
    }

    private static NotFoundException notFound(UUID walletId) {
        return new NotFoundException("Wallet by id " + walletId + " not found");
    }

    /**
     * Keeps everybody else away from the wallet until the transaction ends and
     * reads it again. Two payments at the same moment would otherwise start from
     * the same balance and spend the same money twice.
     */
    private Wallet lock(Wallet wallet) {
        // Reading again drops whatever is not written yet, so write it first
        entityManager.flush();
        entityManager.refresh(wallet, LockModeType.PESSIMISTIC_WRITE);

        return wallet;
    }

    @Transactional
    public Transaction transfer(User sender, TransferRequest transferRequest) {

        Wallet senderWallet = getById(transferRequest.getWalletId());
        Wallet receiverWallet = getReceivingWallet(transferRequest.getRecipientUsername().strip());

        if (isWalletOwnedByUser(sender, receiverWallet)) {
            throw new RejectedException("recipientUsername", "This is your own username. Enter somebody else's.");
        }

        // Always in the same order, so two people paying each other at the same
        // moment do not wait for one another
        Stream.of(senderWallet, receiverWallet)
                .sorted(Comparator.comparing(Wallet::getId))
                .forEach(this::lock);

        String receiver = receiverWallet.getOwner().getUsername();
        String note = transferRequest.getNote() == null || transferRequest.getNote().isBlank()
                ? null : transferRequest.getNote().strip();
        Purpose.PurposeBuilder purpose = Purpose.builder()
                .description(TRANSFER_DESCRIPTION_FORMAT.formatted(
                        senderWallet.getOwner().getUsername(), receiver, transferRequest.getAmount()))
                .category(TransactionCategory.TRANSFER)
                .note(note);

        // The authenticated user is passed through rather than the wallet's own
        // owner, so charge() can actually reject a wallet id that is not theirs.
        Transaction withdrawalTransaction = charge(sender, senderWallet.getId(), transferRequest.getAmount(),
                purpose.counterparty(receiver).build());

        if (withdrawalTransaction.getStatus() == TransactionStatus.SUCCEEDED) {
            credit(receiverWallet.getId(), transferRequest.getAmount(),
                    purpose.counterparty(sender.getUsername()).build());
        }

        return withdrawalTransaction;
    }


    /** The main wallet, or the oldest one that is not frozen. */
    private Wallet getReceivingWallet(String recipientUsername) {

        List<Wallet> wallets = walletRepository.findByOwnerUsername(recipientUsername);

        return wallets.stream()
                .filter(this::isActiveWallet)
                .min(Comparator.comparing(Wallet::isMain).reversed().thenComparing(Wallet::getCreatedOn))
                .orElseThrow(() -> new RejectedException("recipientUsername", wallets.isEmpty()
                        ? "Nobody here is called %s. Check the spelling.".formatted(recipientUsername)
                        : "%s cannot receive money at the moment.".formatted(recipientUsername)));
    }
}
