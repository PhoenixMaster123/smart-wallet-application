package app.card;

import app.CommittedChanges;
import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.DuePayment;
import app.card.model.RecurringPayment;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.exception.NotFoundException;
import app.job.RecurringPaymentJob;
import app.schedule.model.Frequency;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.dto.CardRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;

/** The job that charges cards for the shops that do so regularly. Everybody begins with €20.00. */
class RecurringPaymentJobTests extends CommittedChanges {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private RecurringPaymentJob job;

    @Autowired
    private RecurringPaymentService recurringService;

    @Autowired
    private BlockedShopService blockedShopService;

    @Autowired
    private CardService cardService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private TransactionTemplate transactions;

    private User dora;

    private Card card;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        card = createCard(false);
    }

    private Card createCard(boolean singleUse) {
        return cardService.create(dora, CardRequest.builder().name("Everyday").wallet(walletOf(dora))
                .colour(CardColour.IRIS).singleUse(singleUse).build());
    }

    /** Pays for the first month, today. */
    private void subscribe(Shop shop, String amount) {
        recurringService.pay(dora, card.getId(), shop, new BigDecimal(amount), Frequency.MONTHLY);
    }

    private RecurringPayment contract() {
        List<RecurringPayment> contracts = recurringService.getAll(dora.getId());
        assertThat(contracts).hasSize(1);
        return contracts.get(0);
    }

    /** The latest first. */
    private List<Transaction> payments() {
        return transactionService.getLatestByUserId(dora.getId(), 50);
    }

    private Callable<Boolean> run(LocalDate today) {
        return () -> {
            job.run(today);
            return true;
        };
    }

    @Test
    @DisplayName("Once per due date, however often the job runs that day")
    void whenTheJobRunsTwice_thenTheShopIsPaidOnce() {
        subscribe(Shop.MAGPIE_MUSIC, "5");
        LocalDate next = TODAY.plusMonths(1);

        job.run(next.minusDays(1));
        assertThat(payments()).hasSize(1);

        job.run(next);
        job.run(next);
        job.run(next.plusDays(1));

        assertThat(payments()).hasSize(2).allSatisfy(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(payment.getCounterparty()).isEqualTo("Magpie Music");
            assertThat(payment.getCategory()).isEqualTo(TransactionCategory.ENTERTAINMENT);
            assertThat(payment.getCard().name()).isEqualTo("Everyday");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.00");
        assertThat(contract().getNextDate()).isEqualTo(TODAY.plusMonths(2));
        assertThat(contract().getLastPayment().getId()).isEqualTo(payments().get(0).getId());
    }

    @Test
    @DisplayName("Dates that have passed while the application was down are made up for")
    void whenSeveralDatesHavePassed_thenEachOfThemIsPaid() {
        subscribe(Shop.MAGPIE_MUSIC, "4");

        job.run(TODAY.plusMonths(3));

        assertThat(payments()).hasSize(4);
        assertThat(balanceOf(dora)).isEqualByComparingTo("4.00");
        assertThat(contract().getNextDate()).isEqualTo(TODAY.plusMonths(4));
    }

    @Test
    void whenTwoJobsRunAtTheSameMoment_thenTheShopIsPaidOnce() throws Exception {
        subscribe(Shop.MAGPIE_MUSIC, "5");

        atOnce(Collections.nCopies(4, run(TODAY.plusMonths(1))));

        assertThat(payments()).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("What a blocked shop asks for is declined. It asks again on the next date, not before")
    void whenTheShopIsBlocked_thenItGetsNothing_untilItIsNot() {
        subscribe(Shop.MAGPIE_MUSIC, "5");
        blockedShopService.setBlocked(dora, Shop.MAGPIE_MUSIC, true);

        job.run(TODAY.plusMonths(1));
        job.run(TODAY.plusMonths(1).plusDays(1));

        assertThat(payments()).hasSize(2).first().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo("Shop is blocked");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");

        blockedShopService.setBlocked(dora, Shop.MAGPIE_MUSIC, false);
        job.run(TODAY.plusMonths(1).plusDays(2));
        assertThat(payments()).hasSize(2);

        job.run(TODAY.plusMonths(2));
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("Ended, or its card deleted, after the job has looked for what is due: nothing is paid")
    void whenItEndsInTheMeantime_thenNothingIsPaid() {
        LocalDate next = TODAY.plusMonths(1);
        subscribe(Shop.MAGPIE_MUSIC, "5");
        subscribe(Shop.TOWN_ENERGY, "6");
        List<DuePayment> due = recurringService.findDue(next);
        assertThat(due).hasSize(2).allMatch(payment -> payment.cardId().equals(card.getId()));

        recurringService.end(dora, due.get(0).id());
        assertThat(recurringService.payNext(due.get(0), next)).isFalse();

        cardService.delete(dora, card.getId());
        assertThat(recurringService.payNext(due.get(1), next)).isFalse();

        assertThat(payments()).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("9.00");
        assertThat(recurringService.getAll(dora.getId())).isEmpty();
    }

    @Test
    void whenItsDayHasNotComeYet_thenNothingIsPaid() {
        LocalDate next = TODAY.plusMonths(1);
        subscribe(Shop.MAGPIE_MUSIC, "5");
        DuePayment payment = recurringService.findDue(next).get(0);

        assertThat(recurringService.payNext(payment, next.minusDays(1))).isFalse();
        assertThat(recurringService.payNext(payment, next)).isTrue();

        assertThat(payments()).hasSize(2);
    }

    @Test
    @DisplayName("A shop that starts by itself to cost money after a trial does not get it from a single-use card")
    void whenTheCardWasForOnePayment_thenTheSecondOneIsDeclined() {
        cardService.delete(dora, card.getId());
        card = createCard(true);
        subscribe(Shop.MAGPIE_MUSIC, "5");

        job.run(TODAY.plusMonths(1));

        assertThat(payments()).first().satisfies(payment ->
                assertThat(payment.getFailureReason()).isEqualTo("Card was already used"));
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("Nothing leaves an account that was deactivated, and it is not charged for that time later")
    void whenTheAccountIsDeactivated_thenNothingIsPaid_untilItIsActiveAgain() {
        subscribe(Shop.MAGPIE_MUSIC, "5");
        userService.switchStatus(dora.getId());

        job.run(TODAY.plusMonths(1));

        assertThat(payments()).hasSize(2).first().satisfies(payment ->
                assertThat(payment.getFailureReason()).isEqualTo("The account was deactivated"));
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");

        userService.switchStatus(dora.getId());
        job.run(TODAY.plusMonths(2));

        assertThat(payments()).hasSize(3);
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.00");
    }

    @RepeatedTest(3)
    @DisplayName("Payments of 3.00 with a limit of 9.00, by hand and by the shop at the same moment: three go through")
    void whenTheCardIsUsedAtTheSameMoment_thenItsLimitHolds() throws Exception {
        cardService.setLimit(dora, card.getId(), new BigDecimal("9.00"));
        subscribe(Shop.MAGPIE_MUSIC, "3");

        List<Callable<Boolean>> actions = new ArrayList<>(Collections.nCopies(4, () ->
                cardService.pay(dora, card.getId(), Shop.CORNER_MARKET, new BigDecimal("3.00")) != null));
        actions.add(2, run(TODAY.plusMonths(1)));
        atOnce(actions);

        assertThat(payments()).hasSize(6)
                .filteredOn(payment -> payment.getStatus() == TransactionStatus.SUCCEEDED).hasSize(3);
        assertThat(balanceOf(dora)).isEqualByComparingTo("11.00");
    }

    @RepeatedTest(3)
    @DisplayName("Whoever ends a contract or deletes the card while the shop charges it gets an answer")
    void whenItEndsAtTheSameMoment_thenBothGetAnAnswer() throws Exception {
        subscribe(Shop.MAGPIE_MUSIC, "3");
        subscribe(Shop.TOWN_ENERGY, "4");
        RecurringPayment radio = recurringService.getAll(dora.getId()).get(0);

        assertThat(atOnce(List.of(run(TODAY.plusMonths(1)),
                () -> cardService.delete(dora, card.getId()) != null,
                () -> {
                    try {
                        return recurringService.end(dora, radio.getId()) != null;
                    } catch (NotFoundException goneWithTheCard) {
                        return true;
                    }
                }))).containsOnly(true);

        assertThat(recurringService.getAll(dora.getId())).isEmpty();
        assertThat(cardService.getAll(dora.getId())).isEmpty();
    }

    @Test
    @DisplayName("A shop whose contract is just being ended waits for that, and then charges nothing")
    void whenItIsBeingEnded_thenTheShopWaitsAndGetsNothing() throws Exception {
        subscribe(Shop.MAGPIE_MUSIC, "3");
        LocalDate nextMonth = TODAY.plusMonths(1);
        DuePayment due = recurringService.findDue(nextMonth).get(0);
        CountDownLatch ended = new CountDownLatch(1);

        List<Boolean> results = atOnce(List.of(
                () -> transactions.execute(status -> {
                    recurringService.end(dora, due.id());
                    ended.countDown();
                    pause();
                    return true;
                }),
                () -> {
                    ended.await();
                    return recurringService.payNext(due, nextMonth);
                }));

        assertThat(results).containsExactly(true, false);
        assertThat(payments()).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("17.00");
    }

    /** Long enough for the other one to come to the contract. */
    private static void pause() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    @DisplayName("Nobody else can end the contract")
    void whenItBelongsToSomebodyElse_thenItGoesOn() throws Exception {
        subscribe(Shop.MAGPIE_MUSIC, "5");
        User emil = register("emil2026");

        assertThat(orNull(() -> recurringService.end(emil, contract().getId())).call()).isNull();

        assertThat(contract().getShop()).isEqualTo(Shop.MAGPIE_MUSIC);
    }
}
