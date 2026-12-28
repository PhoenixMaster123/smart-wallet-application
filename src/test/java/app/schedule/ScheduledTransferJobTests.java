package app.schedule;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.job.ScheduledTransferJob;
import app.language.Texts;
import app.schedule.model.Frequency;
import app.schedule.model.ScheduledTransfer;
import app.schedule.repository.ScheduledTransferRepository;
import app.schedule.service.ScheduledTransferService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.dto.ScheduleRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The job that makes the transfers that are due. Both people have €20.00. */
public class ScheduledTransferJobTests extends CommittedChanges {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private ScheduledTransferJob job;

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ScheduledTransferRepository scheduleRepository;

    @Autowired
    private TransactionService transactionService;

    private User dora;

    private User emil;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        emil = register("emil2026");
    }

    private UUID schedule(User from, User to, String amount, Frequency frequency, LocalDate firstDay) {
        return scheduleService.create(from, ScheduleRequest.builder()
                .wallet(walletOf(from)).username(to.getUsername()).amount(new BigDecimal(amount))
                .frequency(frequency).firstDay(firstDay).note("Rent").build()).getId();
    }

    private ScheduledTransfer find(UUID id) {
        return scheduleRepository.findById(id).orElseThrow();
    }

    private List<Transaction> paymentsOf(User user) {
        return transactionService.getLatestByUserId(user.getId(), 50);
    }

    @Test
    @DisplayName("Once per due date, however often the job runs that day")
    void whenTheJobRunsTwice_thenThePaymentIsMadeOnce() {
        LocalDate firstDay = LocalDate.of(2031, 1, 31);
        UUID id = schedule(dora, emil, "5", Frequency.MONTHLY, firstDay);

        job.run(firstDay.minusDays(1));
        assertThat(paymentsOf(dora)).isEmpty();

        job.run(firstDay);
        job.run(firstDay);
        job.run(firstDay.plusDays(1));

        assertThat(paymentsOf(dora)).singleElement().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(payment.getCounterparty()).isEqualTo("emil2026");
            assertThat(payment.getNote()).isEqualTo("Rent");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
        assertThat(balanceOf(emil)).isEqualByComparingTo("25.00");
        assertThat(find(id).getNextDate()).isEqualTo("2031-02-28");
    }

    @Test
    void whenTwoJobsRunAtTheSameMoment_thenThePaymentIsMadeOnce() throws Exception {
        LocalDate firstDay = TODAY.plusDays(1);
        schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);

        atOnce(List.of(() -> run(firstDay), () -> run(firstDay), () -> run(firstDay), () -> run(firstDay)));

        assertThat(paymentsOf(dora)).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("Paused or deleted after the job has looked for what is due: nothing is paid")
    void whenItChangesInTheMeantime_thenNothingIsPaid() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID paused = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);
        UUID deleted = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);
        assertThat(scheduleService.findDue(firstDay)).containsExactly(paused, deleted);

        scheduleService.setPaused(dora, paused, true);
        scheduleService.remove(dora, deleted);

        assertThat(scheduleService.payNext(paused, firstDay)).isFalse();
        assertThat(scheduleService.payNext(deleted, firstDay)).isFalse();
        assertThat(paymentsOf(dora)).isEmpty();
    }

    @Test
    void whenItsDayHasNotComeYet_thenNothingIsPaid() {
        LocalDate firstDay = TODAY.plusDays(3);
        UUID id = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);

        assertThat(scheduleService.payNext(id, firstDay.minusDays(1))).isFalse();
        assertThat(scheduleService.payNext(id, firstDay)).isTrue();

        assertThat(paymentsOf(dora)).hasSize(1);
    }

    @Test
    void whenItIsForOneself_thenItIsNotScheduled() {
        assertThatThrownBy(() -> schedule(dora, dora, "5", Frequency.ONCE, TODAY.plusDays(1)))
                .isInstanceOf(RejectedException.class).hasMessageContaining("your own username");

        assertThat(scheduleService.getComingUp(dora.getId())).isEmpty();
    }

    private boolean run(LocalDate day) {
        job.run(day);
        return true;
    }

    @Test
    @DisplayName("What was due while the application was down is made up for, one payment per date")
    void whenTheApplicationWasDown_thenEveryDateIsMadeUpFor() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);

        job.run(firstDay.plusDays(16));

        assertThat(paymentsOf(dora)).hasSize(3);
        assertThat(balanceOf(dora)).isEqualByComparingTo("5.00");
        assertThat(find(id).getNextDate()).isEqualTo(firstDay.plusWeeks(3));
    }

    @Test
    void whenItIsOnlyOnce_thenItIsDoneAfterwards() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "5", Frequency.ONCE, firstDay);

        job.run(firstDay);
        job.run(firstDay.plusYears(1));

        assertThat(paymentsOf(dora)).hasSize(1);
        assertThat(find(id).getNextDate()).isNull();
        assertThat(scheduleService.getComingUp(dora.getId())).isEmpty();
        assertThat(scheduleService.getDone(dora.getId())).singleElement()
                .satisfies(done -> assertThat(done.paymentStatus()).isEqualTo(TransactionStatus.SUCCEEDED));
    }

    @Test
    @DisplayName("A payment that fails says why, is not tried again that day, and does not stop the next one")
    void whenThereIsNotEnough_thenItFailsForThisDate() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "20.01", Frequency.WEEKLY, firstDay);

        job.run(firstDay);
        job.run(firstDay);

        assertThat(paymentsOf(dora)).singleElement().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo("Not enough funds");
        });
        assertThat(find(id).getLastPayment().getFailureReason()).isEqualTo("Not enough funds");
        assertThat(find(id).getNextDate()).isEqualTo(firstDay.plusWeeks(1));

        walletService.topUp(dora, walletOf(dora), new BigDecimal("10"));
        job.run(firstDay.plusWeeks(1));

        assertThat(balanceOf(dora)).isEqualByComparingTo("9.99");
        assertThat(find(id).getLastPayment().getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("Somebody who cannot receive money stops neither the entry about it nor the other payments")
    void whenTheRecipientCannotReceive_thenThePaymentFails_andTheOthersAreMade() {
        User fred = register("fred2026");
        LocalDate firstDay = TODAY.plusDays(1);
        UUID toEmil = schedule(dora, emil, "5", Frequency.MONTHLY, firstDay);
        UUID toFred = schedule(dora, fred, "6", Frequency.MONTHLY, firstDay.plusDays(1));
        walletService.setFrozen(emil, walletOf(emil), true);

        job.run(firstDay.plusDays(1));

        assertThat(find(toEmil).getLastPayment()).satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(Texts.reason(payment.getFailureReason(), payment.getCounterparty()))
                    .isEqualTo("emil2026 cannot receive money at the moment.");
            assertThat(payment.getCounterparty()).isEqualTo("emil2026");
            assertThat(payment.getAmount()).isEqualByComparingTo("5.00");
            assertThat(payment.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
            assertThat(payment.getNote()).isEqualTo("Rent");
        });
        assertThat(find(toEmil).getNextDate()).isEqualTo(firstDay.plusMonths(1));
        assertThat(find(toFred).getLastPayment().getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
        assertThat(balanceOf(dora)).isEqualByComparingTo("14.00");
        assertThat(paymentsOf(emil)).isEmpty();
    }

    @Test
    void whenTheOwnWalletIsFrozen_thenThePaymentSaysSo() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "5", Frequency.MONTHLY, firstDay);
        walletService.setFrozen(dora, walletOf(dora), true);

        job.run(firstDay);

        assertThat(find(id).getLastPayment().getFailureReason()).isEqualTo("Inactive wallet");
        assertThat(balanceOf(dora)).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("Nothing leaves an account that was deactivated, and nothing piles up until it is active again")
    void whenTheAccountIsDeactivated_thenThePaymentsFail_untilItIsActiveAgain() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);
        userService.switchStatus(dora.getId());

        job.run(firstDay.plusWeeks(1));

        assertThat(paymentsOf(dora)).hasSize(2).allSatisfy(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo("The account was deactivated");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("20.00");

        userService.switchStatus(dora.getId());
        job.run(firstDay.plusWeeks(2));

        assertThat(find(id).getLastPayment().getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
        assertThat(balanceOf(dora)).isEqualByComparingTo("15.00");
    }

    @Test
    void whenItIsPaused_thenNothingIsPaid_untilItGoesOn() {
        LocalDate firstDay = TODAY.plusDays(1);
        UUID id = schedule(dora, emil, "5", Frequency.WEEKLY, firstDay);

        scheduleService.setPaused(dora, id, true);
        job.run(firstDay.plusWeeks(2));

        assertThat(paymentsOf(dora)).isEmpty();

        scheduleService.setPaused(dora, id, false);
        job.run(firstDay);

        assertThat(paymentsOf(dora)).hasSize(1);
    }
}
