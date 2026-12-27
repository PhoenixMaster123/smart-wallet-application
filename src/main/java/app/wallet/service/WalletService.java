package app.wallet.service;

import app.event.SuccessfulChargeEvent;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.transaction.model.Conversion;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Service
public class WalletService {

    private static final String SMART_WALLET_IDENTIFIER = "SMART WALLET PLATFORM";
    private static final String INACTIVE_WALLET_FAILURE_REASON = "Inactive wallet";
    private static final String INSUFFICIENT_FUNDS_FAILURE_REASON = "Not enough funds";
    private static final String DEACTIVATED_ACCOUNT_FAILURE_REASON = "The account was deactivated";
    private static final String TRANSFER_DESCRIPTION_FORMAT = "Transfer %s <> %s (%s %s)";
    private static final String TOP_UP_DESCRIPTION_FORMAT = "Top-up %s %s";
    private static final String WALLET_NOT_OWNED_BY_USER_FAILURE_REASON = "Wallet not owned by user";

    private static final BigDecimal INITIAL_WALLET_BALANCE = new BigDecimal("20.00");

    private static final String FIRST_WALLET_NICKNAME = "Vault Zero";


    private final WalletRepository walletRepository;
    private final TransactionService transactionService;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;
    private final ExchangeRates exchangeRates;

    @Autowired
    public WalletService(WalletRepository walletRepository, TransactionService transactionService,
                         ApplicationEventPublisher eventPublisher, EntityManager entityManager,
                         ExchangeRates exchangeRates) {
        this.walletRepository = walletRepository;
        this.transactionService = transactionService;
        this.eventPublisher = eventPublisher;
        this.entityManager = entityManager;
        this.exchangeRates = exchangeRates;
    }

    @Transactional
    public Transaction withdrawal(User user, UUID walletId, BigDecimal price, String description) {
        return chargePrice(user, walletId, price, Purpose.of(description));
    }

    /** Charges a wallet for something that has a price in euros. */
    @Transactional
    public Transaction chargePrice(User user, UUID walletId, BigDecimal price, Purpose purpose) {

        Wallet wallet = getById(walletId);
        Currency currency = wallet.getCurrency();

        if (currency.equals(ExchangeRates.EURO) || price.signum() == 0 || !isWalletOwnedByUser(user, wallet)) {
            return charge(user, walletId, price, purpose);
        }

        return charge(user, walletId, exchangeRates.price(price, currency), purpose.toBuilder()
                .conversion(new Conversion(price, ExchangeRates.EURO,
                        exchangeRates.rate(currency, ExchangeRates.EURO), null))
                .build());
    }

    /**
     * Takes money out of a wallet, or records why that was not possible. The entry
     * belongs to the one who asked, so it tells nothing about somebody else's wallet.
     */
    @Transactional
    public Transaction charge(User user, UUID walletId, BigDecimal amount, Purpose purpose) {

        Wallet wallet = lock(getById(walletId));
        boolean own = isWalletOwnedByUser(user, wallet);
        Transaction transaction = startWithdrawal(user, wallet, amount, purpose);

        // Ownership is checked first: who the wallet belongs to decides whether the
        // caller may see anything about it at all, before its balance leaks a reason.
        if (!own) {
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

            if (purpose.category() == null || !purpose.category().isInternal()) {
                SuccessfulChargeEvent event = SuccessfulChargeEvent.builder()
                        .userId(user.getId())
                        .walletId(walletId)
                        .amount(amount)
                        .email(user.getEmail())
                        .createdOn(LocalDateTime.now())
                        .build();
                eventPublisher.publishEvent(event);
            }
        }

        transaction.setBalanceLeft(own ? wallet.getBalance() : BigDecimal.ZERO);

        Transaction recorded = transactionService.upsert(transaction);
        if (transaction.getStatus() == TransactionStatus.SUCCEEDED) {
            recordForOther(wallet, user, recorded);
        }
        return recorded;
    }

    /** What moves in a wallet of two people is in the activity of both. */
    private void recordForOther(Wallet wallet, User user, Transaction recorded) {
        wallet.getOther(user.getId()).ifPresent(other -> transactionService.upsert(recorded.copyFor(other)));
    }

    /** The same if nobody waits for it. Nothing leaves an account that was deactivated. */
    @Transactional
    public Transaction chargeUnattended(User user, UUID walletId, BigDecimal amount, Purpose purpose) {
        return user.isActive() ? charge(user, walletId, amount, purpose)
                : decline(user, walletId, amount, purpose, DEACTIVATED_ACCOUNT_FAILURE_REASON);
    }

    /** Records a payment that was turned down before it came to the wallet. */
    @Transactional
    public Transaction decline(User user, UUID walletId, BigDecimal amount, Purpose purpose, String reason) {

        Wallet wallet = getOwn(user, walletId);

        Transaction transaction = startWithdrawal(user, wallet, amount, purpose);
        transaction.setStatus(TransactionStatus.FAILED);
        transaction.setFailureReason(reason);
        transaction.setBalanceLeft(wallet.getBalance());

        return transactionService.upsert(transaction);
    }

    /** The entry for money that is to leave a wallet. How that went is still missing. */
    private Transaction startWithdrawal(User user, Wallet wallet, BigDecimal amount, Purpose purpose) {

        Currency currency = isWalletOwnedByUser(user, wallet) ? wallet.getCurrency() : ExchangeRates.EURO;

        return Transaction.builder()
                .owner(user)
                .sender(wallet.getId().toString())
                .receiver(SMART_WALLET_IDENTIFIER)
                .amount(amount)
                .currency(currency)
                .euros(exchangeRates.inEuro(amount, currency))
                .type(TransactionType.WITHDRAWAL)
                .description(purpose.description())
                .category(purpose.category())
                .counterparty(purpose.counterparty())
                .note(purpose.note())
                .conversion(purpose.conversion())
                .card(purpose.card())
                .roundUpOf(purpose.roundUpOf())
                .createdOn(LocalDateTime.now())
                .build();
    }

    /** Whether they can use it, alone or together with somebody. */
    public boolean isWalletOwnedByUser(User user, Wallet wallet) {
        return wallet.isUsedBy(user.getId());
    }

    public boolean isActiveWallet(Wallet wallet) {
        return wallet.getStatus() == WalletStatus.ACTIVE;
    }

    /** @param field where the form that asked for it shows the problem */
    public void requireActive(Wallet wallet, String field) {
        if (!isActiveWallet(wallet)) {
            throw new RejectedException(field, "%s is frozen. Unfreeze it first.".formatted(wallet.getNickname()));
        }
    }

    public boolean hasSufficientFunds(Wallet wallet, BigDecimal amount) {
        return wallet.getBalance().compareTo(amount) >= 0;
    }

    @Transactional
    public Transaction deposit(UUID walletId, BigDecimal topUpAmount, String description) {
        return credit(getById(walletId).getOwner(), walletId, topUpAmount, Purpose.of(description));
    }

    /** @param user who can use the wallet and either puts the money there or gets it from somebody */
    @Transactional
    public Transaction credit(User user, UUID walletId, BigDecimal amount, Purpose purpose) {

        Wallet wallet = lock(getById(walletId));

        if (wallet.getStatus() == WalletStatus.INACTIVE) {

            return transactionService.createNewTransaction(
                    user,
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

        Transaction recorded = transactionService.createNewTransaction(
                user,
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
        recordForOther(wallet, user, recorded);

        return recorded;
    }

    public Wallet createDefaultWallet(User user) {

        Wallet wallet = Wallet.builder()
                .owner(user)
                .status(WalletStatus.ACTIVE)
                .nickname(FIRST_WALLET_NICKNAME)
                .balance(INITIAL_WALLET_BALANCE)
                .currency(ExchangeRates.EURO)
                .createdOn(LocalDateTime.now())
                .updatedOn(LocalDateTime.now())
                .main(true)
                .build();

        return walletRepository.save(wallet);
    }

    /**
     * Opens another, empty wallet if the plan still allows one. With this isolation only the wallets are locked and
     * not the place where the next one goes, so of two forms that are sent at once, one is told why it is refused.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Wallet open(User user, String nickname, Currency currency) {

        // Counted after the lock, so two requests at the same moment cannot both take the last free place
        walletRepository.lockAllByOwnerId(user.getId());
        int count = walletRepository.countByOwnerId(user.getId());

        if (!WalletUtils.isEligibleToUnlockNewWallet(user.getPlan(), count)) {
            throw new RejectedException("nickname", "Your %s plan includes %s. Switch to a larger plan to open more."
                    .formatted(user.getPlan().getDisplayName(), user.getPlan().getWalletLimitLabel()));
        }

        return walletRepository.save(create(user, nickname, currency));
    }

    /** One that is empty, and that nobody has yet: it is not saved. */
    public Wallet create(User user, String nickname, Currency currency) {

        if (!exchangeRates.getCurrencies().contains(currency)) {
            throw new RejectedException("currency", "Choose one from the list");
        }

        return Wallet.builder()
                .owner(user)
                .status(WalletStatus.ACTIVE)
                .nickname(nickname)
                .balance(BigDecimal.ZERO.setScale(2))
                .currency(currency)
                .createdOn(LocalDateTime.now())
                .updatedOn(LocalDateTime.now())
                .main(false)
                .build();
    }

    /** Adds money to one of the user's wallets. */
    @Transactional
    public Wallet topUp(User user, UUID walletId, BigDecimal amount) {

        Wallet wallet = lockOwn(user, walletId);

        if (!isActiveWallet(wallet)) {
            throw new RejectedException("amount", "%s is frozen. Unfreeze it before you add money."
                    .formatted(wallet.getNickname()));
        }

        credit(user, wallet.getId(), amount, Purpose.builder()
                .description(TOP_UP_DESCRIPTION_FORMAT.formatted(amount.setScale(2), wallet.getCurrency()))
                .category(TransactionCategory.TOP_UP)
                .build());

        return wallet;
    }

    @Transactional
    public Wallet rename(User user, UUID walletId, String nickname) {

        Wallet wallet = lockOwn(user, walletId);
        wallet.setNickname(nickname);
        wallet.setUpdatedOn(LocalDateTime.now());

        return walletRepository.save(wallet);
    }

    /** A frozen wallet keeps its money but can neither send nor receive any. */
    @Transactional
    public Wallet setFrozen(User user, UUID walletId, boolean frozen) {

        Wallet wallet = lockOwn(user, walletId);
        wallet.setStatus(frozen ? WalletStatus.INACTIVE : WalletStatus.ACTIVE);
        wallet.setUpdatedOn(LocalDateTime.now());

        return walletRepository.save(wallet);
    }

    /** Money from other users arrives in the main wallet, so there is always exactly one, and nobody shares it. */
    @Transactional
    public Wallet makeMain(User user, UUID walletId) {

        List<Wallet> wallets = walletRepository.lockAllByOwnerId(user.getId());
        Wallet chosen = wallets.stream()
                .filter(wallet -> wallet.getId().equals(walletId) && !wallet.isShared())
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

    /**
     * All wallets of the user, without one that somebody else has opened for the two of them. Until the transaction
     * ends, everybody else who asks for them has to wait.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Wallet> lockAllOf(User user) {
        return walletRepository.lockAllByOwnerId(user.getId());
    }

    /**
     * Shuts the wallets of somebody who leaves, so nothing arrives there any more.
     *
     * @return those that are still open, because there is money in them
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Wallet> closeAllOf(User user) {

        List<Wallet> wallets = lockAllOf(user);
        // What is in them may have been read before that
        wallets.forEach(this::lock);

        wallets.stream().filter(Predicate.not(Wallet::hasMoney)).forEach(wallet -> {
            wallet.setStatus(WalletStatus.INACTIVE);
            wallet.setUpdatedOn(LocalDateTime.now());
        });

        return wallets.stream().filter(Wallet::hasMoney).toList();
    }

    /** A wallet of the user that nobody else can change until the transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Wallet lockOwn(User user, UUID walletId) {
        return requireUse(user, lock(getOwn(user, walletId)));
    }

    /** Two wallets of the user that nobody else can change until the transaction ends, in the given order. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Wallet> lockOwn(User user, UUID firstId, UUID secondId) {

        List<Wallet> wallets = List.of(getOwn(user, firstId), getOwn(user, secondId));
        lockAll(wallets);
        wallets.forEach(wallet -> requireUse(user, wallet));

        return wallets;
    }

    /** One that the user can use, alone or together with somebody. */
    public Wallet getOwn(User user, UUID walletId) {
        return requireUse(user, getById(walletId));
    }

    /** Whoever shares it may have left it since it was read, so this is asked again after every lock. */
    private static Wallet requireUse(User user, Wallet wallet) {
        if (!wallet.isUsedBy(user.getId())) {
            throw notFound(wallet.getId());
        }
        return wallet;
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

    /**
     * Always in the same order, so payments in opposite directions do not wait for one another. It is the order in
     * which the database locks all wallets of a person: by their bytes, while UUIDs compare themselves as numbers
     * that can be negative.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAll(List<Wallet> wallets) {
        wallets.stream().sorted(Comparator.comparing(wallet -> wallet.getId().toString())).forEach(this::lock);
    }

    @Transactional
    public Transaction transfer(User sender, TransferRequest transferRequest) {

        BigDecimal amount = transferRequest.getAmount();
        Wallet senderWallet = getById(transferRequest.getWalletId());
        Currency paidIn = senderWallet.getCurrency();
        Wallet receiverWallet = getReceivingWallet(transferRequest.getRecipientUsername().strip(), paidIn);
        String receiver = receiverWallet.getOwner().getUsername();

        if (isWalletOwnedByUser(sender, receiverWallet)) {
            throw new RejectedException("recipientUsername", "This is your own username. Enter somebody else's.");
        }

        String note = Purpose.noteOf(transferRequest.getNote());

        if (!isWalletOwnedByUser(sender, senderWallet)) {
            // Only leaves a failed entry behind
            return charge(sender, senderWallet.getId(), amount, Purpose.builder()
                    .category(TransactionCategory.TRANSFER)
                    .note(note)
                    .description(TRANSFER_DESCRIPTION_FORMAT.formatted(
                            sender.getUsername(), receiver, amount, ExchangeRates.EURO))
                    .counterparty(receiver)
                    .build());
        }

        lockAll(List.of(senderWallet, receiverWallet));

        if (!isActiveWallet(receiverWallet)) {
            // Frozen while this was waiting for the lock
            throw cannotReceive("recipientUsername", receiverWallet.getOwner());
        }

        BigDecimal arriving = exchangeRates.convert(amount, paidIn, receiverWallet.getCurrency());

        if (arriving.signum() == 0) {
            throw new RejectedException("amount", "This is too little to convert it for %s".formatted(receiver));
        }

        return send(sender, senderWallet, receiverWallet.getOwner(), receiverWallet, amount, arriving, note);
    }

    /** A transfer that nobody waits for, so whatever is wrong with it is recorded as the reason why it failed. */
    @Transactional
    public Transaction transferUnattended(User sender, TransferRequest transferRequest) {

        if (!sender.isActive()) {
            return declineTransfer(sender, transferRequest, DEACTIVATED_ACCOUNT_FAILURE_REASON);
        }

        try {
            return transfer(sender, transferRequest);
        } catch (RejectedException e) {
            // Turned down before any money was moved, so there is nothing to take back
            return declineTransfer(sender, transferRequest, e.getMessage());
        }
    }

    private Transaction declineTransfer(User sender, TransferRequest transferRequest, String reason) {

        UUID walletId = transferRequest.getWalletId();
        String receiver = transferRequest.getRecipientUsername();
        BigDecimal amount = transferRequest.getAmount();

        return decline(sender, walletId, amount, Purpose.builder()
                .category(TransactionCategory.TRANSFER)
                .counterparty(receiver)
                .note(Purpose.noteOf(transferRequest.getNote()))
                .description(TRANSFER_DESCRIPTION_FORMAT.formatted(
                        sender.getUsername(), receiver, amount, getOwn(sender, walletId).getCurrency()))
                .build(), reason);
    }

    /**
     * Sends money of which a certain amount has to arrive. If the wallets have
     * different currencies, the sender pays what that takes.
     *
     * @param receiver somebody else
     * @param into     a wallet that the receiver can use. The sender may share it with them.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Transaction payInto(User receiver, Wallet into, BigDecimal arriving, User sender, UUID walletId,
                               String note) {

        Wallet from = getOwn(sender, walletId);

        if (from.getId().equals(into.getId())) {
            throw new RejectedException("wallet", "The money goes into %s. Choose another wallet."
                    .formatted(into.getNickname()));
        }
        lockAll(List.of(from, into));
        requireUse(sender, from);
        requireActive(from, "wallet");

        if (!canReceive(receiver, into)) {
            throw cannotReceive("wallet", receiver);
        }

        BigDecimal price = exchangeRates.price(arriving, into.getCurrency(), from.getCurrency());

        if (!hasSufficientFunds(from, price)) {
            throw new RejectedException("wallet", "There is not that much in %s".formatted(from.getNickname()));
        }

        return send(sender, from, receiver, into, price, arriving, note);
    }

    /**
     * For one wallet that pays several people. All that could take part are locked together, because one after the
     * other they would come in another order than for everybody else.
     *
     * @return those who cannot receive anything at the moment
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<User> lockToPay(Wallet from, List<User> receivers) {

        List<Wallet> theirs = receivers.stream()
                .flatMap(receiver -> walletRepository.findByOwnerUsername(receiver.getUsername()).stream()).toList();
        lockAll(Stream.concat(Stream.of(from), theirs.stream()).toList());

        return receivers.stream().filter(receiver -> theirs.stream()
                .noneMatch(wallet -> isWalletOwnedByUser(receiver, wallet) && canReceive(wallet))).toList();
    }

    /** Takes the amount out of one wallet and puts what arrives of it into the other. Both have to be locked. */
    private Transaction send(User sender, Wallet from, User receiver, Wallet into, BigDecimal amount,
                             BigDecimal arriving, String note) {

        Currency paidIn = from.getCurrency();
        Currency arrivesIn = into.getCurrency();
        boolean converted = !arrivesIn.equals(paidIn);
        BigDecimal rate = exchangeRates.rate(paidIn, arrivesIn);

        Purpose.PurposeBuilder purpose = Purpose.builder()
                .category(TransactionCategory.TRANSFER)
                .note(note)
                .description(TRANSFER_DESCRIPTION_FORMAT.formatted(
                        sender.getUsername(), receiver.getUsername(), amount, paidIn));

        Transaction withdrawal = charge(sender, from.getId(), amount, purpose
                .counterparty(receiver.getUsername())
                .conversion(converted ? new Conversion(arriving, arrivesIn, rate, null) : null)
                .build());

        if (withdrawal.getStatus() == TransactionStatus.SUCCEEDED) {
            credit(receiver, into.getId(), arriving, purpose
                    .counterparty(sender.getUsername())
                    .conversion(converted ? new Conversion(amount, paidIn, rate, null) : null)
                    .build());
        }

        return withdrawal;
    }

    private Wallet getReceivingWallet(String recipientUsername, Currency currency) {

        List<Wallet> wallets = walletRepository.findByOwnerUsername(recipientUsername);

        return chooseReceiving(wallets, currency).orElseThrow(() -> wallets.isEmpty()
                ? RejectedException.unknownPerson("recipientUsername", recipientUsername)
                : cannotReceive("recipientUsername", wallets.get(0).getOwner()));
    }

    /** Where money in this currency would arrive. Empty if nobody can send that person any at the moment. */
    public Optional<Wallet> findReceivingWallet(String username, Currency currency) {
        return chooseReceiving(walletRepository.findByOwnerUsername(username), currency);
    }

    /** One in the same currency if there is any, and of those the main wallet or the oldest one. */
    private Optional<Wallet> chooseReceiving(List<Wallet> wallets, Currency currency) {
        return wallets.stream()
                .filter(this::canReceive)
                .min(Comparator.comparing((Wallet wallet) -> !wallet.getCurrency().equals(currency))
                        .thenComparing(wallet -> !wallet.isMain())
                        .thenComparing(Wallet::getCreatedOn));
    }

    /** Whoever is deactivated could not get at the money. The sender is not told which of the two it is. */
    public boolean canReceive(Wallet wallet) {
        return canReceive(wallet.getOwner(), wallet);
    }

    private boolean canReceive(User person, Wallet wallet) {
        return isActiveWallet(wallet) && person.isActive() && isWalletOwnedByUser(person, wallet);
    }

    private static RejectedException cannotReceive(String field, User person) {
        return person.isClosed() ? RejectedException.closedAccount(field, person.getUsername())
                : new RejectedException(field, "%s cannot receive money at the moment."
                        .formatted(person.getUsername()));
    }
}
