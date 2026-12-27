package app.group;

import app.CommittedChanges;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.exception.RejectedException;
import app.group.model.BillEntry;
import app.group.model.BillKind;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.repository.BillGroupRepository;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.group.service.GroupService;
import app.group.service.SettlementService;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.service.NotificationCentre;
import app.request.model.PaymentRequest;
import app.request.model.PaymentRequestStatus;
import app.request.repository.PaymentRequestRepository;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.AccountClosingService;
import app.web.dto.BillRequest;
import app.web.dto.CardRequest;
import app.web.dto.GroupRequest;
import app.web.dto.PayRequest;
import app.web.dto.SettleRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** What happens at the same moment in a group, and who is told what. Dora, Emil and Fay have €20.00 each. */
@DisplayName("Groups while others change them")
public class GroupTests extends CommittedChanges {

    private static final Currency EURO = Currency.getInstance("EUR");

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupLedger ledger;

    @Autowired
    private GroupBillService billService;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private BillGroupRepository groupRepository;

    @Autowired
    private PaymentRequestRepository requestRepository;

    @Autowired
    private CardService cardService;

    @Autowired
    private AccountClosingService closingService;

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private User emil;

    private User fay;

    private UUID vienna;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
        fay = register("fay_2026");
        vienna = groupService.create(dora, GroupRequest.builder()
                .name("Vienna").currency(EURO).people("emil2026 fay_2026").build()).getId();
        groupService.join(emil, vienna);
        groupService.join(fay, vienna);
    }

    private GroupState state() {
        return ledger.getState(vienna);
    }

    private UUID member(User person) {
        return state().of(person.getId()).member();
    }

    private BigDecimal balance(User person) {
        return state().of(person.getId()).balance();
    }

    /** One of them has paid something and adds it. */
    private BillRequest bill(String amount, User paidBy, User... people) {
        return BillRequest.builder().amount(new BigDecimal(amount)).description("Dinner").paidBy(member(paidBy))
                .people(Arrays.stream(people).map(this::member).toList()).build();
    }

    private UUID add(User person, String amount, User... people) {
        return billService.add(person, vienna, bill(amount, person, people)).getId();
    }

    private static SettleRequest settle(String amount, User owner) {
        return SettleRequest.builder().amount(new BigDecimal(amount)).wallet(walletOf(owner)).build();
    }

    private List<BillEntry> bills() {
        return billService.getPage(vienna, 1).bills();
    }

    private boolean leave(User person) {
        groupService.leave(person, vienna);
        return true;
    }

    private boolean close(User person) {
        closingService.close(userService.getById(person.getId()), "123123");
        return true;
    }

    private void spendEverything(User person) {
        walletService.withdrawal(person, walletOf(person), balanceOf(person), "Everything");
    }

    private void assertThatItAddsUp() {
        assertThat(state().people().stream().map(GroupPerson::balance).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    /** Whoever has paid in the group has paid just that, and nobody has got anything else. */
    private void assertThatTheMoneyIsWhereTheGroupSays() {
        for (User person : List.of(dora, emil, fay)) {
            BigDecimal expected = new BigDecimal("20.00");
            for (BillEntry paid : bills().stream().filter(bill -> bill.kind() == BillKind.PAID).toList()) {
                if (paid.payer().equals(person.getId())) {
                    expected = expected.subtract(paid.amount());
                } else if (paid.getShareOf(person.getId()) != null) {
                    expected = expected.add(paid.amount());
                }
            }
            assertThat(balanceOf(person)).as(person.getUsername()).isEqualByComparingTo(expected);
        }
    }

    private List<Notification> newsOf(User user) {
        waitForNotifications();
        return notificationCentre.getLatest(user.getId());
    }

    private Notification latestOf(User user) {
        return newsOf(user).get(0);
    }

    /* ----------------------------------------------------- at the same time */

    @RepeatedTest(3)
    @DisplayName("Everybody adds, removes and pays at the same moment: what they owe and get still adds up")
    void whenEverybodyChangesSomething_thenItAddsUp() throws Exception {
        add(dora, "9.00", dora, emil, fay);
        UUID wrong = add(emil, "3.00", dora, emil, fay);
        List<Callable<Object>> changes = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            String amount = i + ".01";
            changes.add(orNull(() -> add(dora, amount, dora, emil, fay)));
            changes.add(orNull(() -> add(emil, amount, dora, fay)));
            changes.add(orNull(() -> add(fay, amount, dora, emil, fay)));
            changes.add(orNull(() -> billService.remove(emil, vienna, wrong)));
        }
        for (User payer : List.of(emil, fay)) {
            BigDecimal owed = balance(payer).negate().max(BigDecimal.ONE);
            changes.add(orNull(() -> settlementService.pay(payer, vienna, member(dora),
                    settle(owed.toPlainString(), payer))));
        }

        atOnce(changes);

        assertThat(bills()).filteredOn(bill -> bill.kind() == BillKind.BILL).hasSize(10);
        assertThatItAddsUp();
        assertThatTheMoneyIsWhereTheGroupSays();
    }

    @RepeatedTest(3)
    @DisplayName("A debt is settled once, in however many ways that happens at the same moment")
    void whenADebtIsSettledSeveralTimesAtOnce_thenItIsPaidOnce() throws Exception {
        add(dora, "10.00", emil);
        UUID ofDora = member(dora);
        UUID ofEmil = member(emil);
        PaymentRequest request = settlementService.ask(dora, vienna, ofEmil, settle("10.00", dora));

        List<Object> results = atOnce(List.of(
                orNull(() -> settlementService.pay(emil, vienna, ofDora, settle("10.00", emil))),
                orNull(() -> settlementService.pay(emil, vienna, ofDora, settle("10.00", emil))),
                orNull(() -> settlementService.markAsPaid(dora, vienna, ofEmil, settle("10.00", dora))),
                orNull(() -> settlementService.payRequest(emil, vienna, request.getId(),
                        PayRequest.builder().wallet(walletOf(emil)).build()))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(state().getDebts()).isEmpty();
        assertThat(bills()).hasSize(2);
        assertThatTheMoneyIsWhereTheGroupSays();
        assertThat(requestRepository.findById(request.getId()).orElseThrow().getStatus())
                .isNotEqualTo(PaymentRequestStatus.OPEN);
    }

    @RepeatedTest(3)
    @DisplayName("Somebody leaves while others add a bill for them: they are gone or owe their share, never both")
    void whenSomebodyLeavesMeanwhile_thenNobodyIsMissing() throws Exception {
        BillRequest bill = bill("9.00", dora, dora, emil, fay);

        List<Object> results = atOnce(List.of(
                orNull(() -> leave(emil)),
                orNull(() -> billService.add(dora, vienna, bill))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThatItAddsUp();
    }

    @RepeatedTest(3)
    void whenTheSamePaymentIsAddedTwiceAtOnce_thenItIsInTheGroupOnce() throws Exception {
        Card card = cardService.create(dora, CardRequest.builder()
                .name("Everyday").wallet(walletOf(dora)).colour(CardColour.IRIS).build());
        Transaction dinner = cardService.pay(dora, card.getId(), Shop.NOODLE_HOUSE, new BigDecimal("9.00"));
        BillRequest bill = bill("9.00", dora, dora, emil, fay);
        bill.setPayment(dinner.getId());

        List<Object> results = atOnce(List.of(
                orNull(() -> billService.add(dora, vienna, bill)),
                orNull(() -> billService.add(dora, vienna, bill)),
                orNull(() -> billService.add(dora, vienna, bill))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(1);
        assertThat(balance(dora)).isEqualByComparingTo("6.00");
    }

    @RepeatedTest(3)
    @DisplayName("When all of them leave at the same moment, nothing of the group is left")
    void whenAllLeaveAtOnce_thenTheGroupIsGone() throws Exception {
        add(dora, "9.00", dora, emil, fay);
        settlementService.ask(dora, vienna, member(emil), settle("3.00", dora));
        settlementService.pay(emil, vienna, member(dora), settle("3.00", emil));
        settlementService.markAsPaid(dora, vienna, member(fay), settle("3.00", dora));

        assertThat(atOnce(List.of(() -> leave(dora), () -> leave(emil), () -> leave(fay)))).doesNotContainNull();

        assertThat(groupRepository.findById(vienna)).isEmpty();
        for (String table : List.of("group_member", "group_bill", "bill_share", "settlement_request")) {
            assertThat(jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class)).as(table).isZero();
        }
        assertThat(balanceOf(dora)).isEqualByComparingTo("23.00");
    }

    @RepeatedTest(3)
    @DisplayName("Two who owe each other something can close their accounts at the same moment. The others stay even")
    void whenTwoCloseTheirAccountsAtOnce_thenBothCan() throws Exception {
        add(dora, "9.00", dora, emil, fay);
        add(emil, "5.00", fay);
        add(dora, "4.00", emil);
        spendEverything(dora);
        spendEverything(emil);

        atOnce(List.of(() -> close(dora), () -> close(emil)));

        assertThat(List.of(dora, emil)).allMatch(person -> userService.getById(person.getId()).isClosed());
        assertThat(state().people()).singleElement().satisfies(person -> {
            assertThat(person.username()).isEqualTo("fay_2026");
            assertThat(person.balance()).isEqualByComparingTo("0");
        });
    }

    @RepeatedTest(3)
    @DisplayName("Whoever closes the account while they pay a debt has paid it, or is still here")
    void whenTheAccountClosesDuringAPayment_thenNothingIsPaidTwice() throws Exception {
        add(dora, "20.00", emil);
        UUID ofDora = member(dora);

        atOnce(List.of(orNull(() -> close(emil)),
                orNull(() -> settlementService.pay(emil, vienna, ofDora, settle("20.00", emil)))));

        assertThat(balanceOf(dora)).isEqualByComparingTo("40.00");
        assertThat(balanceOf(emil)).isZero();
        assertThat(state().getDebts()).isEmpty();
        assertThat(bills()).extracting(BillEntry::kind).containsExactlyInAnyOrder(BillKind.BILL, BillKind.PAID);
    }

    @RepeatedTest(3)
    @DisplayName("The last places in a group are only given away once")
    void whenSeveralAreInvitedAtOnce_thenThereAreNotTooMany() throws Exception {
        for (int i = 1; i <= 10; i++) {
            groupService.invite(dora, vienna, register("guest_" + i).getUsername());
        }
        List<Callable<Object>> invitations = new ArrayList<>();
        for (int i = 11; i <= 13; i++) {
            String name = register("guest_" + i).getUsername();
            invitations.add(orNull(() -> groupService.invite(dora, vienna, name)));
            invitations.add(orNull(() -> groupService.invite(emil, vienna, name)));
        }

        assertThat(atOnce(invitations)).filteredOn(Objects::nonNull).hasSize(2);

        assertThat(state().invited()).hasSize(12).extracting(GroupPerson::id).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("A payment waits until another change of the group is finished, and then looks at the amounts again")
    void whenABillIsAddedFirst_thenAnOldAmountIsNotPaid() {
        add(dora, "10.00", emil);
        UUID ofDora = member(dora);

        CompletableFuture<Object> paying = transactions.execute(status -> {
            add(dora, "1.00", emil);
            CompletableFuture<Object> late = CompletableFuture.supplyAsync(() -> {
                try {
                    return settlementService.pay(emil, vienna, ofDora, settle("10.00", emil));
                } catch (RejectedException e) {
                    return e.getMessage();
                }
            });
            // It has to wait for this transaction
            assertThatThrownBy(() -> late.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            return late;
        });

        assertThat(Objects.requireNonNull(paying).join())
                .isEqualTo("The amounts in Vienna have changed. Look at them again.");
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
        assertThat(balance(emil)).isEqualByComparingTo("-11.00");
    }

    /* -------------------------------------------------------- being told it */

    @Test
    void whenSomebodyIsInvited_thenTheyAreTold_untilTheyHaveAnswered() {
        User gus = register("gus_2026");
        UUID invitation = groupService.invite(emil, vienna, "gus_2026").getId();

        assertThat(newsOf(gus)).singleElement().satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.GROUP_INVITATION);
            assertThat(news.getTitle()).isEqualTo("emil2026 invites you to Vienna");
            assertThat(news.getDetail()).isEqualTo("Join it to share bills, or decline the invitation.");
            assertThat(news.getLink()).isEqualTo("/groups#" + invitation);
            assertThat(news.getReadOn()).isNull();
        });

        groupService.join(gus, vienna);

        assertThat(newsOf(gus)).singleElement().satisfies(news -> assertThat(news.getReadOn()).isNotNull());
        assertThat(latestOf(emil)).extracting(Notification::getKind, Notification::getTitle, Notification::getLink)
                .containsExactly(NotificationKind.GROUP_JOINED, "gus_2026 is in Vienna now", "/groups/" + vienna);
        assertThat(newsOf(dora)).extracting(Notification::getTitle).doesNotContain("gus_2026 is in Vienna now");

        // With a second click on the button
        groupService.join(gus, vienna);

        assertThat(newsOf(emil)).filteredOn(news -> news.getTitle().equals("gus_2026 is in Vienna now")).hasSize(1);
    }

    @Test
    @DisplayName("Whoever has invited somebody is told when they decline, unless they have left the group themselves")
    void whenAnInvitationIsDeclined_orWithdrawn_thenItIsNoLongerNew() {
        User gus = register("gus_2026");
        User hal = register("hal_2026");
        User ida = register("ida_2026");
        groupService.invite(emil, vienna, "gus_2026");
        UUID withdrawn = groupService.invite(emil, vienna, "hal_2026").getId();
        groupService.invite(fay, vienna, "ida_2026");
        waitForNotifications();

        groupService.decline(gus, vienna);
        groupService.withdraw(dora, vienna, withdrawn);
        leave(fay);
        groupService.decline(ida, vienna);

        for (User person : List.of(gus, hal, ida)) {
            assertThat(newsOf(person)).singleElement().satisfies(news -> assertThat(news.getReadOn()).isNotNull());
        }
        assertThat(latestOf(emil)).extracting(Notification::getKind, Notification::getTitle).containsExactly(
                NotificationKind.GROUP_DECLINED, "gus_2026 declined your invitation to Vienna");
        assertThat(newsOf(emil)).filteredOn(news -> news.getKind() == NotificationKind.GROUP_DECLINED).hasSize(1);
        assertThat(newsOf(fay)).noneMatch(news -> news.getKind() == NotificationKind.GROUP_DECLINED);
    }

    @Test
    @DisplayName("Those who take part in a bill and the one who has paid it are told, not the one who has added it")
    void whenABillIsAdded_thenThoseItIsAboutAreTold() {
        waitForNotifications();
        int before = newsOf(fay).size();

        billService.add(dora, vienna, bill("9.00", emil, dora, emil));

        assertThat(latestOf(emil)).extracting(Notification::getKind, Notification::getTitle, Notification::getDetail,
                Notification::getLink).containsExactly(NotificationKind.GROUP_BILL,
                "dora2026 added Dinner to Vienna", "You have paid €9.00. Your share is €4.50.", "/groups/" + vienna);
        assertThat(newsOf(dora)).noneMatch(news -> news.getKind() == NotificationKind.GROUP_BILL);
        assertThat(newsOf(fay)).hasSize(before);

        billService.add(dora, vienna, bill("8.00", emil, dora, fay));
        assertThat(latestOf(emil).getDetail()).isEqualTo("You have paid €8.00 for the others.");
        assertThat(latestOf(fay).getDetail()).isEqualTo("emil2026 has paid €8.00. Your share is €4.00.");
    }

    @Test
    void whenABillIsRemoved_thenThoseItWasAboutAreTold() {
        UUID dinner = add(dora, "9.00", dora, emil);
        waitForNotifications();
        int before = newsOf(fay).size();

        billService.remove(dora, vienna, dinner);

        assertThat(latestOf(emil)).extracting(Notification::getKind, Notification::getTitle, Notification::getDetail,
                Notification::getLink).containsExactly(NotificationKind.GROUP_BILL_REMOVED,
                "dora2026 removed Dinner from Vienna", "Your share of it was €4.50.", "/groups/" + vienna);
        assertThat(newsOf(dora)).noneMatch(news -> news.getKind() == NotificationKind.GROUP_BILL_REMOVED);
        assertThat(newsOf(fay)).hasSize(before);
    }

    @Test
    @DisplayName("If a debt is paid, the money is the news. If it is only marked as paid, the group says so")
    void whenADebtIsSettled_thenTheOtherOneIsTold() {
        add(dora, "6.00", emil, fay);
        settlementService.pay(emil, vienna, member(dora), settle("3.00", emil));

        assertThat(latestOf(dora)).extracting(Notification::getTitle, Notification::getDetail)
                .containsExactly("emil2026 sent you €3.00", "“Vienna”");
        assertThat(newsOf(dora)).noneMatch(news -> news.getKind() == NotificationKind.GROUP_SETTLED);

        settlementService.markAsPaid(dora, vienna, member(fay), settle("3.00", dora));
        assertThat(latestOf(fay)).extracting(Notification::getKind, Notification::getTitle, Notification::getDetail)
                .containsExactly(NotificationKind.GROUP_SETTLED,
                        "dora2026 marked your €3.00 in Vienna as paid", "You no longer owe it to them.");

        billService.remove(dora, vienna, bills().get(0).id());
        assertThat(latestOf(fay)).extracting(Notification::getKind, Notification::getTitle, Notification::getDetail)
                .containsExactly(NotificationKind.GROUP_BILL_REMOVED,
                        "Your €3.00 in Vienna is no longer marked as paid", "You owe it to dora2026 again.");
    }

    @Test
    @DisplayName("When an account is closed, those who owe something there or get something back are told")
    void whenSomebodyClosesTheirAccount_thenTheOthersKnowWhatIsWrittenOff() {
        add(dora, "9.00", dora, emil, fay);
        add(fay, "5.00", dora);
        spendEverything(dora);

        close(dora);

        assertThat(newsOf(emil)).filteredOn(news -> news.getKind() == NotificationKind.GROUP_SETTLED)
                .extracting(Notification::getTitle, Notification::getDetail).containsExactly(tuple(
                        "dora2026 has closed the account and left Vienna",
                        "The €1.00 that you owed them is written off."));
        assertThat(newsOf(fay)).filteredOn(news -> news.getKind() == NotificationKind.GROUP_SETTLED).isEmpty();
    }
}
