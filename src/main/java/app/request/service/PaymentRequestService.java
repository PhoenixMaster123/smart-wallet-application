package app.request.service;

import app.event.RequestAnswered;
import app.event.RequestSent;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.request.model.PaymentChoice;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.model.RequestEntry;
import app.request.model.Split;
import app.request.repository.PaymentRequestRepository;
import app.transaction.model.Purpose;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.AskRequest;
import app.web.dto.PayRequest;
import app.web.dto.SplitRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * Asking other users for money. A request is always locked before the wallets
 * that pay for it, and answered only while it is open.
 */
@Service
public class PaymentRequestService {

    private static final int ANSWERED_SHOWN = 20;

    private static final int PEOPLE_PER_BILL = 20;

    private final PaymentRequestRepository requestRepository;
    private final UserService userService;
    private final WalletService walletService;
    private final ExchangeRates exchangeRates;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public PaymentRequestService(PaymentRequestRepository requestRepository, UserService userService,
                                 WalletService walletService, ExchangeRates exchangeRates,
                                 ApplicationEventPublisher eventPublisher) {
        this.requestRepository = requestRepository;
        this.userService = userService;
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
        this.eventPublisher = eventPublisher;
    }

    /** What this user is asked for and what they ask for, as long as nobody has answered. */
    public List<RequestEntry> getOpen(UUID userId) {
        return requestRepository.findOpen(userId);
    }

    /** The latest ones that were paid, declined or cancelled. */
    public List<RequestEntry> getAnswered(UUID userId) {
        return requestRepository.findAnswered(userId, Limit.of(ANSWERED_SHOWN));
    }

    /** How many requests wait for this user to pay or decline them. */
    public int countToPay(UUID userId) {
        return requestRepository.countByPayerIdAndStatus(userId, PaymentRequestStatus.OPEN);
    }

    /** What an amount that somebody asks for would take from each of these wallets. */
    public List<PaymentChoice> getChoices(BigDecimal amount, Currency currency, List<Wallet> wallets) {

        Function<Wallet, BigDecimal> priceFrom = wallet ->
                exchangeRates.price(amount, currency, wallet.getCurrency());

        // One with the same currency is better, but it has to have enough
        Optional<Wallet> suggested = wallets.stream()
                .filter(walletService::isActiveWallet)
                .filter(wallet -> walletService.hasSufficientFunds(wallet, priceFrom.apply(wallet)))
                .min(Comparator.comparing(wallet -> !wallet.getCurrency().equals(currency)));

        return wallets.stream()
                .map(wallet -> new PaymentChoice(wallet, priceFrom.apply(wallet),
                        walletService.isActiveWallet(wallet), suggested.filter(wallet::equals).isPresent()))
                .toList();
    }

    @Transactional
    public PaymentRequest ask(User requester, AskRequest form) {

        Wallet wallet = getReceivingWallet(requester, form.getWallet());
        User payer = userService.getOther(requester, form.getUsername().strip(), "username");

        return save(requester, payer, wallet, form.getAmount(), form.getNote());
    }

    /** One request for each of the others, or none at all if one of them is not possible. */
    @Transactional
    public List<PaymentRequest> split(User requester, SplitRequest form) {

        List<String> names = form.getNames();
        if (names.isEmpty()) {
            throw new RejectedException("people", "Enter who pays a share");
        }
        if (names.size() > PEOPLE_PER_BILL) {
            throw new RejectedException("people", "Split it between at most %d people".formatted(PEOPLE_PER_BILL));
        }

        Wallet wallet = getReceivingWallet(requester, form.getWallet());
        List<User> payers = names.stream().map(name -> userService.getByUsername(name, "people")).toList();

        if (payers.stream().anyMatch(payer -> payer.getId().equals(requester.getId()))) {
            throw new RejectedException("people", "Leave out your own username.");
        }
        if (payers.stream().map(User::getId).distinct().count() < payers.size()) {
            throw new RejectedException("people", "Enter everybody only once.");
        }

        List<Split.Share> shares = Split.of(form.getAmount(), names, form.isSharing()).shares();
        if (shares.stream().anyMatch(share -> share.amount().signum() == 0)) {
            throw new RejectedException("amount", "This is too little to split it between %d people"
                    .formatted(names.size() + (form.isSharing() ? 1 : 0)));
        }

        return IntStream.range(0, payers.size())
                .mapToObj(i -> save(requester, payers.get(i), wallet, shares.get(i).amount(), form.getNote()))
                .toList();
    }

    private Wallet getReceivingWallet(User requester, UUID walletId) {

        if (walletId == null) {
            throw new RejectedException("wallet", "Choose a wallet");
        }

        Wallet wallet = walletService.lockOwn(requester, walletId);
        walletService.requireActive(wallet, "wallet");

        return wallet;
    }

    private PaymentRequest save(User requester, User payer, Wallet wallet, BigDecimal amount, String note) {

        PaymentRequest request = requestRepository.save(PaymentRequest.builder()
                .requester(requester)
                .payer(payer)
                .wallet(wallet)
                .amount(amount)
                .note(Purpose.noteOf(note))
                .status(PaymentRequestStatus.OPEN)
                .createdOn(LocalDateTime.now())
                .build());
        eventPublisher.publishEvent(new RequestSent(request.getId()));

        return request;
    }

    /** Sends exactly what was asked for, for what the page said that it takes. */
    @Transactional
    public Transaction pay(User payer, UUID requestId, PayRequest form) {

        PaymentRequest request = lockToPay(payer, requestId);
        Wallet into = request.getWallet();
        Wallet from = walletService.getOwn(payer, form.getWallet());
        exchangeRates.requireShown(form.getRatesDate(), into.getCurrency(), from.getCurrency(), "wallet");

        Transaction payment = walletService.payInto(
                request.getRequester(), into, request.getAmount(), payer, from.getId(), request.getNote());
        answer(request, PaymentRequestStatus.PAID);

        return payment;
    }

    @Transactional
    public PaymentRequest decline(User payer, UUID requestId) {
        return answer(lockToPay(payer, requestId), PaymentRequestStatus.DECLINED);
    }

    @Transactional
    public PaymentRequest cancel(User requester, UUID requestId) {
        return answer(requireOpen(requestRepository.lockByIdAndRequesterId(requestId, requester.getId()), requestId),
                PaymentRequestStatus.CANCELLED);
    }

    /** For somebody who leaves: they will not pay what they are asked for, and need nothing any more. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endAllOf(UUID userId) {
        requestRepository.lockOpen(userId).forEach(request -> answer(request,
                request.getPayer().getId().equals(userId)
                        ? PaymentRequestStatus.DECLINED : PaymentRequestStatus.CANCELLED));
    }

    /** For somebody who leaves a wallet that they have shared: nothing should arrive there for them any more. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelAllInto(UUID requesterId, UUID walletId) {
        requestRepository.findOpenInto(walletId, requesterId)
                .forEach(requestId -> end(requestId, PaymentRequestStatus.CANCELLED));
    }

    /** Until the transaction ends, nobody can answer the request. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID requestId) {
        requestRepository.lockById(requestId);
    }

    /** Ends a request that nobody needs to answer any more, unless somebody has just done that. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void end(UUID requestId, PaymentRequestStatus status) {
        requestRepository.lockById(requestId)
                .filter(request -> request.getStatus() == PaymentRequestStatus.OPEN)
                .ifPresent(request -> answer(request, status));
    }

    /** A request that this person can still answer. Until the transaction ends, nobody else can. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentRequest lockToPay(User payer, UUID requestId) {
        return requireOpen(requestRepository.lockByIdAndPayerId(requestId, payer.getId()), requestId);
    }

    private static PaymentRequest requireOpen(Optional<PaymentRequest> found, UUID requestId) {

        PaymentRequest request = found.orElseThrow(
                () -> new NotFoundException("Request by id " + requestId + " not found"));

        if (request.getStatus() != PaymentRequestStatus.OPEN) {
            throw new RejectedException("This request has already been %s.".formatted(request.getStatus().getWord()));
        }
        return request;
    }

    private PaymentRequest answer(PaymentRequest request, PaymentRequestStatus status) {
        request.setStatus(status);
        request.setAnsweredOn(LocalDateTime.now());
        eventPublisher.publishEvent(new RequestAnswered(request.getId()));

        return requestRepository.save(request);
    }
}
