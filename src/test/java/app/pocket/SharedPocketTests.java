package app.pocket;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.notification.model.Notification;
import app.notification.model.NotificationKind;
import app.notification.service.NotificationCentre;
import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.model.SharedPocket;
import app.pocket.service.PocketService;
import app.pocket.service.SharedPocketService;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.SubscriptionService;
import app.user.model.User;
import app.user.service.AccountClosingService;
import app.wallet.model.Wallet;
import app.web.dto.ContributionRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import app.web.dto.UpgradeRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

/** Several people and one pocket. Everybody begins with €20.00, and Dora has put €8.00 of hers into Holiday. */
public class SharedPocketTests extends CommittedChanges {

    @Autowired
    private PocketService pocketService;

    @Autowired
    private SharedPocketService sharedPocketService;

    @Autowired
    private AccountClosingService closingService;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private ExchangeRates exchangeRates;

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private User emil;

    private User fay;

    private UUID holiday;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
        fay = register("fay_2026");
        holiday = pocket(dora, "Holiday");
        pocketService.moveIn(dora, holiday, new BigDecimal("8"));
    }

    private UUID pocket(User owner, String name) {
        return pocketService.create(owner, PocketRequest.builder().name(name).wallet(walletOf(owner)).build()).getId();
    }

    private void letJoin(User person) {
        sharedPocketService.invite(dora, holiday, person.getUsername());
        sharedPocketService.join(person, holiday);
    }

    private Pocket add(User person, UUID pocketId, String amount) {
        return sharedPocketService.add(person, pocketId, ContributionRequest.builder()
                .amount(new BigDecimal(amount)).wallet(walletOf(person)).build());
    }

    private SharedPocket shared() {
        return sharedPocketService.getShared(pocketService.getAll(dora.getId())).get(holiday);
    }

    private BigDecimal remaining(User person) {
        return shared().members().stream().filter(member -> member.getPerson().getId().equals(person.getId()))
                .map(PocketMember::getRemaining).findFirst().orElseThrow();
    }

    /** What all of them have together, in their wallets and in Holiday. */
    private BigDecimal everything() {
        BigDecimal inPockets = pocketService.getAll(dora.getId()).stream().map(Pocket::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return List.of(dora, emil, fay).stream().map(this::balanceOf).reduce(inPockets, BigDecimal::add);
    }

    private List<Notification> newsOf(User user) {
        waitForNotifications();
        return notificationCentre.getLatest(user.getId());
    }

    /* ----------------------------------------------------- at the same time */

    @RepeatedTest(3)
    @DisplayName("Everybody moves money at the same moment: no cent appears or disappears")
    void whenAllOfThemMoveMoney_thenTheSumStays() throws Exception {
        letJoin(emil);
        letJoin(fay);
        List<Callable<Object>> moves = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            moves.add(orNull(() -> add(emil, holiday, "1.50")));
            moves.add(orNull(() -> add(fay, holiday, "0.70")));
            moves.add(orNull(() -> pocketService.takeOut(dora, holiday, new BigDecimal("3.10"))));
            moves.add(orNull(() -> walletService.transfer(emil, transfer(emil, dora, "0.25"))));
        }

        atOnce(moves);

        assertThat(everything()).isEqualByComparingTo("60.00");
        SharedPocket shared = shared();
        assertThat(shared.getOfOwner()).isNotNegative();
        assertThat(shared.members()).allSatisfy(member ->
                assertThat(member.getRemaining()).isBetween(BigDecimal.ZERO, member.getAdded()));
        assertThat(shared.members()).extracting(member -> member.getAdded().toPlainString())
                .containsExactly("6.00", "2.80");
    }

    @Test
    @DisplayName("What is worth less than a cent for somebody cannot be sent back: nothing moves until it is taken out")
    void whenTooLittleIsLeftToConvertIt_thenNothingMoves_andItSaysWhatToDo() {
        subscriptionService.upgrade(fay, UpgradeRequest.builder().period(SubscriptionPeriod.MONTHLY)
                .walletId(walletOf(fay)).build(), SubscriptionType.PREMIUM);
        fay = userService.getById(fay.getId());
        Wallet dollars = walletService.open(fay, "Dollars", Currency.getInstance("USD"));
        UUID trip = pocketService.create(fay, PocketRequest.builder()
                .name("New York").wallet(dollars.getId()).build()).getId();
        sharedPocketService.invite(fay, trip, "emil2026");
        sharedPocketService.join(emil, trip);
        sharedPocketService.add(emil, trip, ContributionRequest.builder().amount(new BigDecimal("5"))
                .wallet(walletOf(emil)).ratesDate(exchangeRates.getDate()).build());
        pocketService.takeOut(fay, trip, new BigDecimal("4.99"));

        // One cent of a dollar is less than one of a euro, and Emil has no dollars
        assertThatThrownBy(() -> pocketService.close(fay, trip)).isInstanceOf(RejectedException.class)
                .hasMessage("emil2026 cannot get their money back at the moment, so nothing has changed. "
                        + "Try it again later, or take it out and settle it with them.");
        assertThat(pocketService.getAll(fay.getId())).singleElement().satisfies(pocket ->
                assertThat(pocket.getBalance()).isEqualByComparingTo("0.01"));
        assertThat(balanceOf(fay)).isEqualByComparingTo("5.00");

        pocketService.takeOut(fay, trip, new BigDecimal("0.01"));
        pocketService.close(fay, trip);
        assertThat(pocketService.getAll(fay.getId())).isEmpty();
        assertThat(balanceOf(fay)).isEqualByComparingTo("5.01");
    }

    private static TransferRequest transfer(User from, User to, String amount) {
        return TransferRequest.builder().walletId(walletOf(from)).recipientUsername(to.getUsername())
                .amount(new BigDecimal(amount)).build();
    }

    @RepeatedTest(3)
    @DisplayName("Money that is on its way when the pocket is closed comes back, or never leaves")
    void whenItIsClosedAtThatMoment_thenNobodyLosesAnything() throws Exception {
        letJoin(emil);
        letJoin(fay);
        add(emil, holiday, "2");

        atOnce(List.of(
                orNull(() -> pocketService.close(dora, holiday)),
                orNull(() -> add(emil, holiday, "5")),
                orNull(() -> add(fay, holiday, "7")),
                orNull(() -> walletService.transfer(fay, transfer(fay, emil, "1"))),
                orNull(() -> walletService.transfer(emil, transfer(emil, dora, "1")))));

        assertThat(pocketService.getAll(dora.getId())).isEmpty();
        assertThat(balanceOf(dora)).isEqualByComparingTo("21.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
        assertThat(balanceOf(fay)).isEqualByComparingTo("19.00");
    }

    @RepeatedTest(3)
    @DisplayName("The last place in a pocket is only given away once, and nobody is in it twice")
    void whenSeveralAreInvitedAtThatMoment_thenThereAreNotTooMany() throws Exception {
        for (int i = 0; i < 7; i++) {
            sharedPocketService.invite(dora, holiday, register("guest_" + i).getUsername());
        }

        // Dora and the seven are eight, so two places are left
        List<Object> results = atOnce(List.of(
                orNull(() -> sharedPocketService.invite(dora, holiday, "emil2026")),
                orNull(() -> sharedPocketService.invite(dora, holiday, "emil2026")),
                orNull(() -> sharedPocketService.invite(dora, holiday, "fay_2026")),
                orNull(() -> sharedPocketService.invite(dora, holiday, register("guest_7").getUsername()))));

        assertThat(results).filteredOn(Objects::nonNull).hasSize(2);
        assertThat(shared().members()).hasSize(9).extracting(member -> member.getPerson().getId())
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Whoever is removed while they add money has it in their wallet afterwards")
    void whenSomebodyIsRemovedMeanwhile_thenTheirMoneyWaitsForTheEnd() throws Exception {
        letJoin(emil);
        add(emil, holiday, "3");
        UUID member = shared().members().get(0).getId();

        CompletableFuture<Object> adding = transactions.execute(status -> {
            sharedPocketService.remove(dora, holiday, member);
            CompletableFuture<Object> late = CompletableFuture.supplyAsync(() -> {
                try {
                    return add(emil, holiday, "4");
                } catch (RejectedException e) {
                    return e.getMessage();
                }
            });
            // It has to wait for this transaction
            assertThatThrownBy(() -> late.get(300, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            return late;
        });

        assertThat(adding.get()).isEqualTo("You are not in this pocket.");
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
        assertThat(shared().members()).isEmpty();
    }

    @RepeatedTest(3)
    @DisplayName("Two people who save in the pockets of each other can close their accounts at the same moment")
    void whenBothLeaveAtOnce_thenBothCan() throws Exception {
        letJoin(emil);
        UUID ofEmil = pocket(emil, "Bicycle");
        sharedPocketService.invite(emil, ofEmil, "dora2026");
        sharedPocketService.join(dora, ofEmil);
        pocketService.takeOut(dora, holiday, new BigDecimal("8"));
        for (User person : List.of(dora, emil)) {
            walletService.withdrawal(person, walletOf(person), new BigDecimal("20.00"), "Everything");
        }

        atOnce(List.of(() -> leave(dora), () -> leave(emil)));

        assertThat(List.of(dora, emil)).allMatch(person -> userService.getById(person.getId()).isClosed());
        assertThat(pocketService.getAll(dora.getId())).isEmpty();
        assertThat(pocketService.getAll(emil.getId())).isEmpty();
    }

    private boolean leave(User person) {
        closingService.close(userService.getById(person.getId()), "123123");
        return true;
    }

    @RepeatedTest(3)
    @DisplayName("An account that closes while money leaves for a pocket: it is in the pocket, or the account stays")
    void whenAMemberLeavesMeanwhile_thenTheMoneyIsSomewhere() throws Exception {
        letJoin(emil);

        atOnce(List.of(orNull(() -> leave(emil)), orNull(() -> add(emil, holiday, "20"))));

        assertThat(everything()).isEqualByComparingTo("60.00");
        if (userService.getById(emil.getId()).isClosed()) {
            assertThat(balanceOf(emil)).isZero();
            assertThat(shared().getOfOthers()).isZero();
        }
    }

    /* -------------------------------------------------------- being told it */

    @Test
    void whenSomebodyIsInvited_thenTheyAreTold_untilTheyHaveAnswered() {
        sharedPocketService.invite(dora, holiday, "emil2026");

        assertThat(newsOf(emil)).singleElement().satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.POCKET_INVITATION);
            assertThat(news.getTitle()).isEqualTo("dora2026 invites you to save for Holiday");
            assertThat(news.getLink()).isEqualTo("/pockets#" + shared().members().get(0).getId());
            assertThat(news.getReadOn()).isNull();
        });

        sharedPocketService.join(emil, holiday);

        assertThat(newsOf(emil)).singleElement().satisfies(news -> assertThat(news.getReadOn()).isNotNull());
        assertThat(newsOf(dora)).singleElement().satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.POCKET_JOINED);
            assertThat(news.getTitle()).isEqualTo("emil2026 saves for Holiday with you now");
            assertThat(news.getLink()).isEqualTo("/pockets");
        });
    }

    @Test
    void whenAnInvitationIsDeclined_orWithdrawn_thenItIsNoLongerNew() {
        sharedPocketService.invite(dora, holiday, "emil2026");
        sharedPocketService.invite(dora, holiday, "fay_2026");
        newsOf(emil);

        sharedPocketService.decline(emil, holiday);
        sharedPocketService.remove(dora, holiday, shared().members().get(0).getId());

        for (User person : List.of(emil, fay)) {
            assertThat(newsOf(person)).singleElement().satisfies(news -> assertThat(news.getReadOn()).isNotNull());
        }
        assertThat(newsOf(dora)).extracting(Notification::getKind, Notification::getTitle).containsExactly(
                tuple(NotificationKind.POCKET_DECLINED, "emil2026 declined your invitation to Holiday"));
    }

    @Test
    @DisplayName("Money for the pocket is news like any other that arrives, with what it is for")
    void whenSomebodyAddsMoney_thenTheOwnerIsTold() {
        letJoin(emil);

        add(emil, holiday, "5");

        assertThat(newsOf(dora)).extracting(Notification::getTitle, Notification::getDetail)
                .contains(tuple("emil2026 sent you €5.00", "“For Holiday”"));
        assertThat(newsOf(emil)).extracting(Notification::getKind).containsExactly(NotificationKind.POCKET_INVITATION);
    }

    @Test
    @DisplayName("Whose money was used is told, not those whose part is still complete")
    void whenTheOwnerUsesMoneyOfOthers_thenTheyAreTold() {
        letJoin(emil);
        letJoin(fay);
        add(emil, holiday, "5");

        pocketService.takeOut(dora, holiday, new BigDecimal("8"));
        assertThat(newsOf(emil)).hasSize(1);

        pocketService.takeOut(dora, holiday, new BigDecimal("2"));

        assertThat(newsOf(emil)).first().satisfies(news -> {
            assertThat(news.getKind()).isEqualTo(NotificationKind.POCKET_USED);
            assertThat(news.getTitle()).isEqualTo("dora2026 has taken €2.00 out of Holiday");
            assertThat(news.getDetail()).isEqualTo("€3.00 of yours is still in it.");
            assertThat(news.getLink()).isEqualTo("/pockets");
        });
        assertThat(newsOf(fay)).hasSize(1);
        assertThat(remaining(emil)).isEqualByComparingTo("3.00");
    }

    @Test
    void whenSomebodyLeaves_thenTheOwnerKnowsWhatStaysInIt() {
        letJoin(emil);
        letJoin(fay);
        add(emil, holiday, "5");

        sharedPocketService.leave(emil, holiday);
        sharedPocketService.leave(fay, holiday);

        assertThat(newsOf(dora)).filteredOn(news -> news.getKind() == NotificationKind.POCKET_LEFT)
                .extracting(Notification::getTitle, Notification::getDetail).containsExactlyInAnyOrder(
                        tuple("emil2026 no longer saves for Holiday",
                                "€5.00 of theirs is still in it. They get it back when you close it."),
                        tuple("fay_2026 no longer saves for Holiday", null));
    }

    @Test
    void whenThePocketIsClosed_thenTheirMoneyIsTheNews() {
        letJoin(emil);
        add(emil, holiday, "5");

        pocketService.close(dora, holiday);

        assertThat(newsOf(emil)).first().extracting(Notification::getTitle, Notification::getDetail)
                .containsExactly("dora2026 sent you €5.00", "“From Holiday”");
        assertThat(newsOf(emil)).allMatch(news -> news.getCreatedOn().isBefore(LocalDateTime.now().plusMinutes(1)));
    }
}
