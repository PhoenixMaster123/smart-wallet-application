package app.pocket;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.job.SavingJob;
import app.notification.model.Notification;
import app.notification.service.NotificationCentre;
import app.pocket.model.Pocket;
import app.pocket.model.SavingPlan;
import app.pocket.repository.PocketRepository;
import app.pocket.service.PocketService;
import app.pocket.service.SavingService;
import app.schedule.model.Frequency;
import app.schedule.model.ScheduledTransfer;
import app.schedule.repository.ScheduledTransferRepository;
import app.schedule.service.ScheduledTransferService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.dto.PocketRequest;
import app.web.dto.SavingRequest;
import app.web.dto.ScheduleRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The job that puts money aside. Dora has €20.00. */
public class SavingJobTests extends CommittedChanges {

    private static final LocalDate FIRST_DAY = LocalDate.now().plusDays(1);

    @Autowired
    private SavingJob job;

    @Autowired
    private SavingService savingService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private PocketRepository pocketRepository;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ScheduledTransferRepository scheduleRepository;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private NotificationCentre notificationCentre;

    @Autowired
    private ConfigurableApplicationContext application;

    private User dora;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
    }

    private UUID pocket(String target) {
        return pocketService.create(dora, PocketRequest.builder().name("Holiday").wallet(walletOf(dora))
                .targetAmount(target == null ? null : new BigDecimal(target)).build()).getId();
    }

    private void save(UUID pocketId, String amount, Frequency frequency, LocalDate firstDay) {
        savingService.setUp(dora, pocketId, SavingRequest.builder()
                .amount(new BigDecimal(amount)).frequency(frequency).firstDay(firstDay).build());
    }

    private Pocket find(UUID pocketId) {
        return pocketRepository.findById(pocketId).orElseThrow();
    }

    private void assertMoney(UUID pocketId, String inWallet, String inPocket) {
        assertThat(balanceOf(dora)).isEqualByComparingTo(inWallet);
        assertThat(find(pocketId).getBalance()).isEqualByComparingTo(inPocket);
    }

    /** The latest first. */
    private List<Transaction> movements() {
        return transactionService.getLatestByUserId(dora.getId(), 50);
    }

    private List<String> told() {
        waitForNotifications();
        return notificationCentre.getLatest(dora.getId()).stream().map(Notification::getTitle).toList();
    }

    private boolean run(LocalDate day) {
        job.run(day);
        return true;
    }

    @Test
    @DisplayName("Once per date, however often the job runs that day")
    void whenTheJobRunsTwice_thenTheMoneyIsPutAsideOnce() {
        UUID holiday = pocket(null);
        LocalDate firstDay = LocalDate.of(2031, 1, 31);
        save(holiday, "5", Frequency.MONTHLY, firstDay);

        job.run(firstDay.minusDays(1));
        assertMoney(holiday, "20.00", "0.00");

        job.run(firstDay);
        job.run(firstDay);
        job.run(firstDay.plusDays(1));

        assertMoney(holiday, "15.00", "5.00");
        assertThat(movements()).singleElement().satisfies(movement -> {
            assertThat(movement.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(movement.getCategory()).isEqualTo(TransactionCategory.POCKET);
            assertThat(movement.getCounterparty()).isEqualTo("Holiday");
            assertThat(movement.getDescription()).isEqualTo("Regular saving to pocket Holiday");
        });
        assertThat(find(holiday).getSaving().nextDate()).isEqualTo("2031-02-28");
        assertThat(told()).as("Money that only moves to one's own pocket is no news").isEmpty();
    }

    @Test
    void whenTwoJobsRunAtTheSameMoment_thenTheMoneyIsPutAsideOnce() throws Exception {
        UUID holiday = pocket(null);
        save(holiday, "5", Frequency.WEEKLY, FIRST_DAY);

        atOnce(List.of(() -> run(FIRST_DAY), () -> run(FIRST_DAY), () -> run(FIRST_DAY), () -> run(FIRST_DAY)));

        assertMoney(holiday, "15.00", "5.00");
        assertThat(movements()).hasSize(1);
    }

    @Test
    @DisplayName("Paused, stopped or closed after the job has looked for what is due: nothing moves")
    void whenItChangesInTheMeantime_thenNothingMoves() {
        UUID paused = pocket(null);
        UUID stopped = pocket(null);
        UUID closed = pocket(null);
        List.of(paused, stopped, closed).forEach(id -> save(id, "5", Frequency.WEEKLY, FIRST_DAY));
        assertThat(savingService.findDue(FIRST_DAY)).containsExactly(paused, stopped, closed);

        savingService.setPaused(dora, paused, true);
        savingService.stop(dora, stopped);
        pocketService.close(dora, closed);

        for (UUID id : List.of(paused, stopped, closed)) {
            assertThat(savingService.saveNext(id, FIRST_DAY)).isFalse();
        }
        assertThat(movements()).isEmpty();
        assertThat(savingService.findDue(FIRST_DAY.plusYears(1))).isEmpty();
    }

    @Test
    @DisplayName("What was due while the application was down is made up for, once per date")
    void whenTheApplicationWasDown_thenEveryDateIsMadeUpFor() {
        UUID holiday = pocket(null);
        save(holiday, "5", Frequency.WEEKLY, FIRST_DAY);

        job.run(FIRST_DAY.plusDays(16));

        assertMoney(holiday, "5.00", "15.00");
        assertThat(find(holiday).getSaving().nextDate()).isEqualTo(FIRST_DAY.plusWeeks(3));
    }

    @Test
    @DisplayName("With the target reached it stops. The last time only what is missing is put aside")
    void whenTheTargetIsReached_thenItStops_andSaysSo() {
        UUID holiday = pocket("12");
        save(holiday, "5", Frequency.WEEKLY, FIRST_DAY);

        job.run(FIRST_DAY.plusWeeks(1));
        assertMoney(holiday, "10.00", "10.00");
        assertThat(told()).isEmpty();

        job.run(FIRST_DAY.plusWeeks(10));

        assertMoney(holiday, "8.00", "12.00");
        assertThat(find(holiday).getSaving()).isNull();
        assertThat(told()).containsExactly("Holiday has reached its target");

        // Money that is taken out for the holiday does not start it again
        pocketService.takeOut(dora, holiday, new BigDecimal("12"));
        job.run(FIRST_DAY.plusYears(1));
        assertMoney(holiday, "20.00", "0.00");
    }

    @Test
    @DisplayName("However the target is reached, nothing more is put aside for it")
    void whenTheTargetIsReachedByHand_orLowered_thenItStopsAsWell() {
        UUID filled = pocket("12");
        UUID lowered = pocket("12");
        UUID paused = pocket("12");
        List.of(filled, lowered, paused).forEach(id -> save(id, "2", Frequency.WEEKLY, FIRST_DAY));
        savingService.setPaused(dora, paused, true);

        pocketService.moveIn(dora, filled, new BigDecimal("11.99"));
        assertThat(find(filled).getSaving()).isNotNull();
        pocketService.moveIn(dora, filled, new BigDecimal("0.01"));

        pocketService.moveIn(dora, lowered, new BigDecimal("4"));
        pocketService.edit(dora, lowered, PocketRequest.builder().name("Weekend")
                .targetAmount(new BigDecimal("4")).build());

        pocketService.moveIn(dora, paused, new BigDecimal("3"));
        pocketService.edit(dora, paused, PocketRequest.builder().name("Gift")
                .targetAmount(new BigDecimal("3")).build());

        assertThat(List.of(filled, lowered, paused)).allSatisfy(id -> assertThat(find(id).getSaving()).isNull());
        assertThat(told()).containsExactlyInAnyOrder("Holiday has reached its target",
                "Weekend has reached its target", "Gift has reached its target");
    }

    @Test
    void whenThereIsNoRegularSaving_thenReachingTheTargetIsNoNews() {
        UUID holiday = pocket("12");

        pocketService.moveIn(dora, holiday, new BigDecimal("12"));

        assertThat(find(holiday).isReached()).isTrue();
        assertThat(told()).isEmpty();
    }

    @Test
    @DisplayName("If there is not enough, it says why, is not tried again that day, and goes on at the next date")
    void whenThereIsNotEnough_thenItFailsForThisDate() {
        UUID holiday = pocket(null);
        save(holiday, "20.01", Frequency.WEEKLY, FIRST_DAY);

        job.run(FIRST_DAY);
        job.run(FIRST_DAY);

        assertMoney(holiday, "20.00", "0.00");
        assertThat(movements()).singleElement().satisfies(movement -> {
            assertThat(movement.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(movement.getFailureReason()).isEqualTo("Not enough funds");
            assertThat(movement.getCounterparty()).isEqualTo("Holiday");
        });
        assertThat(find(holiday).getSaving().nextDate()).isEqualTo(FIRST_DAY.plusWeeks(1));

        walletService.topUp(dora, walletOf(dora), new BigDecimal("10"));
        job.run(FIRST_DAY.plusWeeks(1));

        assertMoney(holiday, "9.99", "20.01");
    }

    @Test
    void whenTheWalletIsFrozen_thenNothingMoves_andTheOthersAreFilled() {
        User emil = register("emil2026");
        UUID holiday = pocket(null);
        save(holiday, "5", Frequency.WEEKLY, FIRST_DAY);
        UUID laptop = pocketService.create(emil, PocketRequest.builder().name("Laptop").wallet(walletOf(emil)).build())
                .getId();
        savingService.setUp(emil, laptop, SavingRequest.builder().amount(new BigDecimal("3"))
                .frequency(Frequency.WEEKLY).firstDay(FIRST_DAY).build());
        walletService.setFrozen(dora, walletOf(dora), true);

        job.run(FIRST_DAY);

        assertMoney(holiday, "20.00", "0.00");
        assertThat(movements()).extracting(Transaction::getFailureReason).containsExactly("Inactive wallet");
        assertThat(find(laptop).getBalance()).isEqualByComparingTo("3.00");
    }

    @Test
    @DisplayName("Nothing moves in an account that was deactivated, and nothing piles up until it is active again")
    void whenTheAccountIsDeactivated_thenNothingMoves_untilItIsActiveAgain() {
        UUID holiday = pocket(null);
        save(holiday, "5", Frequency.WEEKLY, FIRST_DAY);
        userService.switchStatus(dora.getId());

        job.run(FIRST_DAY.plusWeeks(1));

        assertMoney(holiday, "20.00", "0.00");
        assertThat(movements()).hasSize(2).extracting(Transaction::getFailureReason)
                .containsOnly("The account was deactivated");

        userService.switchStatus(dora.getId());
        job.run(FIRST_DAY.plusWeeks(2));

        assertMoney(holiday, "15.00", "5.00");
    }

    @Test
    @DisplayName("When it goes on after a pause, the dates that have passed are skipped and the others stay the same")
    void whenItGoesOnAfterAPause_thenPassedDatesAreSkipped() {
        UUID holiday = pocket(null);
        save(holiday, "5", Frequency.MONTHLY, FIRST_DAY);
        savingService.setPaused(dora, holiday, true);

        job.run(FIRST_DAY.plusMonths(3));
        assertMoney(holiday, "20.00", "0.00");

        savingService.setPaused(dora, holiday, false);
        assertThat(find(holiday).getSaving()).isEqualTo(
                new SavingPlan(new BigDecimal("5.00"), Frequency.MONTHLY, FIRST_DAY, FIRST_DAY));

        // As if it had begun three weeks ago and been paused before its second date
        Pocket pocket = find(holiday);
        LocalDate begun = LocalDate.now().minusDays(22);
        pocket.setSaving(new SavingPlan(new BigDecimal("5.00"), Frequency.WEEKLY, begun, null));
        pocketRepository.save(pocket);
        savingService.setPaused(dora, holiday, false);

        assertThat(find(holiday).getSaving().nextDate()).isEqualTo(begun.plusWeeks(4));
    }

    @Test
    void whenThereIsNothingToPause_thenItSaysSo() {
        UUID holiday = pocket(null);

        assertThatThrownBy(() -> savingService.setPaused(dora, holiday, false))
                .isInstanceOf(RejectedException.class).hasMessage("Nothing is put into Holiday regularly.");
        assertThat(savingService.stop(dora, holiday).getSaving()).isNull();
    }

    @Test
    @DisplayName("At the start everything that is overdue is made up for, and what has to be paid comes first")
    void whenTheApplicationStarts_thenTransfersAreMadeBeforeAnythingIsPutAside() {
        User emil = register("emil2026");
        UUID holiday = pocket(null);
        save(holiday, "10", Frequency.WEEKLY, FIRST_DAY);
        ScheduledTransfer rent = scheduleService.create(dora, ScheduleRequest.builder().wallet(walletOf(dora))
                .username("emil2026").amount(new BigDecimal("15")).frequency(Frequency.WEEKLY).firstDay(FIRST_DAY).build());
        LocalDate today = LocalDate.now();
        rent.setNextDate(today);
        scheduleRepository.save(rent);
        Pocket pocket = find(holiday);
        pocket.setSaving(new SavingPlan(new BigDecimal("10.00"), Frequency.WEEKLY, today, today));
        pocketRepository.save(pocket);

        application.publishEvent(new ApplicationReadyEvent(
                new SpringApplication(), new String[0], application, Duration.ZERO));

        assertThat(balanceOf(emil)).isEqualByComparingTo("35.00");
        assertMoney(holiday, "5.00", "0.00");
        assertThat(movements()).extracting(Transaction::getStatus)
                .containsExactlyInAnyOrder(TransactionStatus.SUCCEEDED, TransactionStatus.FAILED);
    }
}
