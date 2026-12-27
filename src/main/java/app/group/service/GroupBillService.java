package app.group.service;

import app.event.BillRemoved;
import app.exception.NotFoundException;
import app.exception.RejectedException;
import app.group.model.BillEntry;
import app.group.model.BillKind;
import app.group.model.BillPage;
import app.group.model.BillShare;
import app.group.model.GroupBill;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.model.ShareEntry;
import app.group.repository.BillShareRepository;
import app.group.repository.GroupBillRepository;
import app.request.model.Split;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.repository.UserRepository;
import app.web.dto.BillRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What the people of a group have paid for each other. */
@Service
public class GroupBillService {

    private static final int BILLS_PER_PAGE = 20;

    private static final int PAYMENTS_SHOWN = 5;

    private final GroupLedger ledger;
    private final GroupBillRepository billRepository;
    private final BillShareRepository shareRepository;
    private final TransactionService transactionService;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GroupBillService(GroupLedger ledger, GroupBillRepository billRepository,
                            BillShareRepository shareRepository, TransactionService transactionService,
                            UserRepository userRepository, ApplicationEventPublisher eventPublisher) {
        this.ledger = ledger;
        this.billRepository = billRepository;
        this.shareRepository = shareRepository;
        this.transactionService = transactionService;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * The latest entries of a group. Whether somebody may see them has to be clear before.
     *
     * @param wanted beginning with 1. After the last page there is only the last one again
     */
    public BillPage getPage(UUID groupId, int wanted) {

        Page<BillEntry> found = billRepository.findLatest(groupId, PageRequest.of(wanted - 1, BILLS_PER_PAGE));
        if (found.isEmpty() && found.getTotalPages() > 0) {
            return getPage(groupId, found.getTotalPages());
        }

        Map<UUID, List<ShareEntry>> shares = found.isEmpty() ? Map.of()
                : shareRepository.findEntriesOf(found.map(BillEntry::id).toList()).stream()
                        .collect(Collectors.groupingBy(ShareEntry::bill));

        return new BillPage(found.map(bill -> bill.with(shares.get(bill.id()))).toList(), wanted,
                Math.max(1, found.getTotalPages()));
    }

    /**
     * What an amount comes to for each of these people, in whole cents that add up to it. Whoever has paid bears the
     * first cent that is left over, and then those who have joined earlier.
     */
    public static Map<GroupPerson, BigDecimal> share(BigDecimal amount, GroupPerson paidBy, List<GroupPerson> people) {

        List<GroupPerson> inOrder = Stream.concat(people.stream().filter(paidBy::equals),
                people.stream().filter(person -> !person.equals(paidBy))).toList();
        List<Split.Share> parts = Split.of(amount,
                inOrder.stream().map(GroupPerson::username).toList(), false).shares();

        Map<GroupPerson, BigDecimal> shares = new LinkedHashMap<>();
        for (int i = 0; i < inOrder.size(); i++) {
            shares.put(inOrder.get(i), parts.get(i).amount());
        }
        return shares;
    }

    @Transactional
    public GroupBill add(User user, UUID groupId, BillRequest form) {

        GroupState state = ledger.lockOwn(user.getId(), groupId);
        Transaction payment = form.getPayment() == null ? null : getPayment(user, state, form.getPayment());
        GroupPerson paidBy = getPayer(state, user.getId(), form)
                .orElseThrow(() -> new RejectedException("paidBy", "Choose who has paid"));
        List<GroupPerson> people = getPeople(state, form.getPeople());

        Map<GroupPerson, BigDecimal> shares = share(form.getAmount(), paidBy, people);
        if (shares.values().stream().anyMatch(share -> share.signum() == 0)) {
            throw new RejectedException("amount", "This is too little to split it between %d people"
                    .formatted(people.size()));
        }

        LocalDateTime now = LocalDateTime.now();
        return ledger.write(GroupBill.builder()
                .group(state.group())
                .kind(BillKind.BILL)
                .paidBy(userRepository.findById(paidBy.id()).orElseThrow())
                .addedBy(user)
                .description(form.getDescription().strip())
                .amount(form.getAmount())
                .paidOn(payment == null ? now : payment.getCreatedOn())
                .createdOn(now)
                .transactionId(form.getPayment())
                .build(), shares.entrySet().stream()
                        .collect(Collectors.toMap(share -> share.getKey().id(), Map.Entry::getValue)));
    }

    /** What comes from somebody's own activity was paid by them, whatever the form says. */
    public static Optional<GroupPerson> getPayer(GroupState state, UUID personId, BillRequest form) {
        return form.getPayment() == null ? state.find(form.getPaidBy()) : Optional.of(state.of(personId));
    }

    /** Only those who have joined. Whoever is just invited could not see what they owe. */
    private static List<GroupPerson> getPeople(GroupState state, List<UUID> members) {

        List<GroupPerson> people = members == null ? List.of() : new LinkedHashSet<>(members).stream()
                .map(member -> state.find(member)
                        .orElseThrow(() -> new RejectedException("people", "Choose who takes part")))
                .toList();

        if (people.isEmpty()) {
            throw new RejectedException("people", "Choose who takes part");
        }
        return people;
    }

    private Transaction getPayment(User user, GroupState state, UUID paymentId) {

        Transaction payment = transactionService.getOwnById(paymentId, user.getId());

        if (!isBill(payment)) {
            throw new RejectedException("amount", "Only what was paid with a card can be added from the activity");
        }
        if (billRepository.existsByGroupIdAndTransactionId(state.group().getId(), paymentId)) {
            throw new RejectedException("amount", "This payment is already in %s".formatted(state.group().getName()));
        }
        return payment;
    }

    /** The latest card payments of somebody that are not in the group yet. */
    public List<Transaction> getPaymentsToShare(UUID personId, UUID groupId) {

        List<Transaction> payments = transactionService.getLatestByCard(personId, PAYMENTS_SHOWN);
        List<UUID> known = payments.isEmpty() ? List.of()
                : billRepository.findPaymentsIn(groupId, payments.stream().map(Transaction::getId).toList());

        return payments.stream().filter(payment -> !known.contains(payment.getId())).toList();
    }

    /**
     * What somebody has bought. Money that went to a person or a pocket is no bill, and what somebody else has paid
     * from a wallet for two is theirs to share.
     */
    public static boolean isBill(Transaction payment) {
        return payment.getCard() != null && payment.getStatus() == TransactionStatus.SUCCEEDED
                && payment.getMadeBy() == null;
    }

    /** For a mistake. Payments through the application stay, because the money has really moved. */
    @Transactional
    public GroupBill remove(User user, UUID groupId, UUID billId) {

        GroupState state = ledger.lockOwn(user.getId(), groupId);
        GroupBill bill = billRepository.findByIdAndGroupId(billId, groupId)
                .orElseThrow(() -> new NotFoundException("Bill by id " + billId + " not found"));
        List<BillShare> shares = shareRepository.findAllByBillId(billId);

        if (bill.getKind() == BillKind.PAID) {
            throw new RejectedException("This was paid through the app, so it stays.");
        }
        boolean added = user.getId().equals(bill.getAddedBy().getId());
        if (bill.getKind() == BillKind.CASH && !added) {
            throw new RejectedException("Only %s can take that back.".formatted(bill.getAddedBy().getUsername()));
        }
        if (!added && !user.getId().equals(bill.getPaidBy().getId())) {
            throw new RejectedException("Only those who have added or paid it can remove it.");
        }
        Stream.concat(Stream.of(bill.getPaidBy()), shares.stream().map(BillShare::getPerson))
                .filter(person -> !state.hasAll(List.of(person.getId()))).findFirst().ifPresent(person -> {
                    throw new RejectedException("%s is no longer in the group, so this stays as it is."
                            .formatted(person.getUsername()));
                });

        ledger.erase(bill);
        eventPublisher.publishEvent(new BillRemoved(bill, shares, user));

        return bill;
    }
}
