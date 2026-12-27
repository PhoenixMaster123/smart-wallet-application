package app.group.service;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.group.model.AskedDebt;
import app.group.model.BillGroup;
import app.group.model.BillKind;
import app.group.model.Debts.Debt;
import app.group.model.GroupBill;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.model.OpenDebt;
import app.group.model.SettlementRequest;
import app.group.repository.SettlementRequestRepository;
import app.request.model.PaymentChoice;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.service.PaymentRequestService;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.AskRequest;
import app.web.dto.PayRequest;
import app.web.dto.SettleRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Settling up in a group: straight away, with a request, or with what was paid in cash. The group is always locked
 * first, then the request and the wallets last, so nothing is paid twice in two ways at the same moment.
 */
@Service
public class SettlementService {

    private static final String WALLET = "wallet";

    private final GroupLedger ledger;
    private final SettlementRequestRepository settlementRepository;
    private final PaymentRequestService requestService;
    private final UserService userService;
    private final WalletService walletService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public SettlementService(GroupLedger ledger, SettlementRequestRepository settlementRepository,
                             PaymentRequestService requestService, UserService userService,
                             WalletService walletService, ExchangeRates exchangeRates) {
        this.ledger = ledger;
        this.settlementRepository = settlementRepository;
        this.requestService = requestService;
        this.userService = userService;
        this.walletService = walletService;
        this.exchangeRates = exchangeRates;
    }

    /** What is left to pay in a group, beginning with what this person has to do with. */
    public List<OpenDebt> getOpen(User reader, GroupState state) {

        List<AskedDebt> asked = settlementRepository.findOpenIn(state.group().getId());

        return state.getDebts().stream()
                .map(debt -> describe(debt, reader, state.group().getCurrency(), findFor(debt, asked).orElse(null)))
                .sorted(Comparator.comparing(debt -> !debt.toPay() && !debt.toGet()))
                .toList();
    }

    private OpenDebt describe(Debt<GroupPerson> debt, User reader, Currency currency, AskedDebt asked) {

        boolean toPay = debt.from().id().equals(reader.getId());
        boolean toGet = debt.to().id().equals(reader.getId());
        List<PaymentChoice> choices = List.of();

        if (toPay) {
            choices = walletService.findReceivingWallet(debt.to().username(), currency)
                    .map(into -> requestService.getChoices(
                            exchangeRates.convert(debt.amount(), currency, into.getCurrency()),
                            into.getCurrency(), reader.getWallets()))
                    .orElse(List.of());
        } else if (toGet) {
            choices = getTargets(debt.amount(), currency, reader.getWallets());
        }
        return new OpenDebt(debt.from(), debt.to(), debt.amount(), toPay, toGet, asked, choices);
    }

    /** What would arrive in each of these wallets. One in the same currency is better. */
    private List<PaymentChoice> getTargets(BigDecimal amount, Currency currency, List<Wallet> wallets) {

        Optional<Wallet> suggested = wallets.stream().filter(walletService::isActiveWallet)
                .min(Comparator.comparing(wallet -> !wallet.getCurrency().equals(currency)));

        return wallets.stream()
                .map(wallet -> new PaymentChoice(wallet, exchangeRates.convert(amount, currency, wallet.getCurrency()),
                        walletService.isActiveWallet(wallet), suggested.filter(wallet::equals).isPresent()))
                .toList();
    }

    private static Optional<AskedDebt> findFor(Debt<GroupPerson> debt, List<AskedDebt> asked) {
        return asked.stream().filter(request -> request.debtor().equals(debt.from().id())
                && request.creditor().equals(debt.to().id())).findFirst();
    }

    /** Pays what the page has shown to somebody in the group. A request for it is answered with that. */
    @Transactional
    public Transaction pay(User payer, UUID groupId, UUID memberId, SettleRequest form) {

        GroupState state = ledger.lockOwn(payer.getId(), groupId);
        BillGroup group = state.group();
        Debt<GroupPerson> debt = requireShown(state, state.of(payer.getId()).member(), memberId, form);
        String receiver = debt.to().username();
        Wallet from = getWallet(payer, form);
        Wallet into = walletService.findReceivingWallet(receiver, group.getCurrency()).orElseThrow(
                () -> new RejectedException("%s cannot receive money at the moment.".formatted(receiver)));
        BigDecimal arriving = convert(debt.amount(), group.getCurrency(), into.getCurrency(), form.getRatesDate());
        exchangeRates.requireShown(form.getRatesDate(), into.getCurrency(), from.getCurrency(), WALLET);

        Optional<AskedDebt> asked = findFor(debt, settlementRepository.findOpenIn(groupId));
        asked.ifPresent(request -> requestService.lock(request.request()));

        Transaction payment = walletService.payInto(
                into.getOwner(), into, arriving, payer, from.getId(), group.getName());
        asked.ifPresent(request -> requestService.end(request.request(),
                request.amount().compareTo(debt.amount()) == 0
                        ? PaymentRequestStatus.PAID : PaymentRequestStatus.CANCELLED));
        ledger.settle(group, debt, BillKind.PAID, payer.getId(), payment.getId());

        return payment;
    }

    /** Asks somebody for what they owe. If they are asked already, only for another amount, that request ends. */
    @Transactional
    public PaymentRequest ask(User creditor, UUID groupId, UUID memberId, SettleRequest form) {

        GroupState state = ledger.lockOwn(creditor.getId(), groupId);
        BillGroup group = state.group();
        Debt<GroupPerson> debt = requireShown(state, memberId, state.of(creditor.getId()).member(), form);
        Optional<AskedDebt> before = findFor(debt, settlementRepository.findOpenIn(groupId));

        if (before.filter(request -> request.amount().compareTo(debt.amount()) == 0).isPresent()) {
            throw new RejectedException("You have already asked %s for this.".formatted(debt.from().username()));
        }

        User debtor = userService.getOther(creditor, debt.from().username(), null);
        Wallet into = getWallet(creditor, form);
        BigDecimal amount = convert(debt.amount(), group.getCurrency(), into.getCurrency(), form.getRatesDate());

        before.ifPresent(request -> requestService.end(request.request(), PaymentRequestStatus.CANCELLED));
        PaymentRequest request = requestService.ask(creditor, AskRequest.builder()
                .amount(amount)
                .username(debtor.getUsername())
                .wallet(into.getId())
                .note(group.getName())
                .build());
        settlementRepository.save(SettlementRequest.builder()
                .group(group)
                .request(request)
                .amount(debt.amount())
                .build());

        return request;
    }

    /** Somebody has got their money in another way, for example in cash. */
    @Transactional
    public GroupBill markAsPaid(User creditor, UUID groupId, UUID memberId, SettleRequest form) {

        GroupState state = ledger.lockOwn(creditor.getId(), groupId);
        Debt<GroupPerson> debt = requireShown(state, memberId, state.of(creditor.getId()).member(), form);
        findFor(debt, settlementRepository.findOpenIn(groupId))
                .ifPresent(request -> requestService.end(request.request(), PaymentRequestStatus.CANCELLED));

        return ledger.settle(state.group(), debt, BillKind.CASH, creditor.getId(), null);
    }

    /**
     * The group in which a request settles something, if there is one. That never changes, so it can be asked before
     * the group is locked.
     */
    public Optional<UUID> getGroupOf(UUID requestId) {
        return settlementRepository.findGroupIdOf(requestId);
    }

    /** Pays a request that somebody was sent from a group, as long as they still owe that much there. */
    @Transactional
    public Transaction payRequest(User payer, UUID groupId, UUID requestId, PayRequest form) {

        Optional<GroupState> state = ledger.lock(groupId);
        requestService.lockToPay(payer, requestId);

        // Nobody leaves the group without ending such a request, and nobody ends one of a group that is gone
        SettlementRequest asked = settlementRepository.findByRequestId(requestId).orElseThrow();
        Debt<GroupPerson> debt = requireOwed(state.orElseThrow(), payer.getId(), asked);
        Transaction payment = requestService.pay(payer, requestId, form);
        ledger.settle(asked.getGroup(), debt, BillKind.PAID, payer.getId(), payment.getId());

        return payment;
    }

    /** Somebody could have deleted the bill since then. If more has come up, the rest is left. */
    private static Debt<GroupPerson> requireOwed(GroupState state, UUID debtor, SettlementRequest asked) {

        UUID creditor = asked.getRequest().getRequester().getId();

        return state.getDebts().stream()
                .filter(debt -> debt.from().id().equals(debtor) && debt.to().id().equals(creditor))
                .filter(debt -> debt.amount().compareTo(asked.getAmount()) >= 0)
                .map(debt -> new Debt<>(debt.from(), debt.to(), asked.getAmount()))
                .findFirst().orElseThrow(() -> haveChanged(state));
    }

    /** For somebody who leaves: they no longer pay what they are asked for there, and get nothing any more. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endRequestsOf(UUID personId, UUID groupId) {
        settlementRepository.findOpenIn(groupId).forEach(asked -> {
            if (asked.creditor().equals(personId)) {
                requestService.end(asked.request(), PaymentRequestStatus.CANCELLED);
            } else if (asked.debtor().equals(personId)) {
                requestService.end(asked.request(), PaymentRequestStatus.DECLINED);
            }
        });
    }

    /** For a group that nobody is in any more. The requests themselves have ended before and stay. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forgetRequestsIn(UUID groupId) {
        settlementRepository.deleteAll(settlementRepository.lockAllIn(groupId));
    }

    /** Nobody settles anything else than what they have seen. Somebody could have added a bill since then. */
    private static Debt<GroupPerson> requireShown(GroupState state, UUID from, UUID to, SettleRequest form) {
        return state.getDebts().stream()
                .filter(debt -> debt.from().member().equals(from) && debt.to().member().equals(to))
                .filter(debt -> form.getAmount() != null && debt.amount().compareTo(form.getAmount()) == 0)
                .findFirst().orElseThrow(() -> haveChanged(state));
    }

    private static RejectedException haveChanged(GroupState state) {
        return new RejectedException(
                "The amounts in %s have changed. Look at them again.".formatted(state.group().getName()));
    }

    private Wallet getWallet(User owner, SettleRequest form) {
        if (form.getWallet() == null) {
            throw new RejectedException(WALLET, "Choose a wallet");
        }
        return walletService.getOwn(owner, form.getWallet());
    }

    private BigDecimal convert(BigDecimal amount, Currency from, Currency to, LocalDate shown) {

        exchangeRates.requireShown(shown, from, to, WALLET);
        BigDecimal converted = exchangeRates.convert(amount, from, to);

        if (converted.signum() == 0) {
            throw new RejectedException("This is too little to convert it to %s.".formatted(to));
        }
        return converted;
    }
}
