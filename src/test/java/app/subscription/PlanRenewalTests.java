package app.subscription;

import app.CommittedChanges;
import app.exception.RejectedException;
import app.job.PlanRenewalJob;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionStatus;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.UpgradeRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The job that lets paid plans go on or end. Dora has a monthly Premium plan and €50.00 left. */
public class PlanRenewalTests extends CommittedChanges {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private PlanRenewalJob job;

    @Autowired
    private PlanRenewalService renewalService;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private TransactionService transactionService;

    private User dora;

    /** The day on which what she has paid for is over. */
    private LocalDate day;

    @BeforeEach
    void setUp() {
        dora = register("dora2026");
        walletService.topUp(dora, walletOf(dora), new BigDecimal("49.99"));
        switchTo(SubscriptionType.PREMIUM, SubscriptionPeriod.MONTHLY);
        day = planOf(dora).getExpiryOn().toLocalDate();
    }

    private Transaction switchTo(SubscriptionType plan, SubscriptionPeriod period) {
        return subscriptionService.upgrade(dora, UpgradeRequest.builder()
                .period(period).walletId(walletOf(dora)).build(), plan);
    }

    /** All of them, the current one first. */
    private List<Subscription> plansOf(User user) {
        return userService.getById(user.getId()).getSubscriptions();
    }

    private Subscription planOf(User user) {
        return plansOf(user).get(0);
    }

    private List<Transaction> chargesOf(User user) {
        return transactionService.getLatestByUserId(user.getId(), 50).stream()
                .filter(payment -> payment.getDescription().startsWith("Renewal")).toList();
    }

    /** Every day, like the application does. */
    private void runFrom(LocalDate first, LocalDate last) {
        first.datesUntil(last.plusDays(1)).forEach(job::run);
    }

    private void expire(User user, LocalDate since) {
        change(user, "update subscription set expiry_on = '%s'".formatted(since));
    }

    /** By the name of the owner, because each database stores the ids in its own way. */
    private void change(User owner, String update) {
        assertThat(jdbcTemplate.update(update + " where status = 'ACTIVE' and owner_id in"
                + " (select id from users where username = ?)", owner.getUsername())).isEqualTo(1);
    }

    private void assertOnStandard() {
        assertThat(planOf(dora)).satisfies(plan -> {
            assertThat(plan.getType()).isEqualTo(SubscriptionType.DEFAULT);
            assertThat(plan.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        });
        assertThat(plansOf(dora)).filteredOn(plan -> plan.getStatus() == SubscriptionStatus.ACTIVE).hasSize(1);
    }

    @Test
    @DisplayName("On its day the plan is paid again, once, and goes on for another month")
    void whenTheTimeIsOver_thenThePlanIsPaidAgain() {
        runFrom(day.minusDays(5), day.minusDays(1));
        assertThat(chargesOf(dora)).isEmpty();

        job.run(day);
        job.run(day);
        job.run(day.plusDays(1));

        assertThat(chargesOf(dora)).singleElement().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(payment.getAmount()).isEqualByComparingTo("19.99");
            assertThat(payment.getCategory()).isEqualTo(TransactionCategory.SUBSCRIPTION);
            assertThat(payment.getDescription()).isEqualTo("Renewal of MONTHLY PREMIUM");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("30.01");
        assertThat(plansOf(dora)).as("the same plan goes on").hasSize(2);
        assertThat(planOf(dora)).satisfies(plan -> {
            assertThat(plan.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
            assertThat(plan.getExpiryOn()).isEqualTo(day.plusMonths(1).atStartOfDay());
        });
    }

    @Test
    void whenItGoesOnForMonths_thenEachOfThemIsPaidOnce() {
        runFrom(TODAY, day.plusMonths(1));

        assertThat(chargesOf(dora)).hasSize(2);
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.02");
    }

    @Test
    @DisplayName("Nobody is charged for a plan that has already expired before they were told, some days earlier")
    void whenItExpiredLongAgo_thenItsOwnerIsToldFirst() {
        expire(dora, TODAY.minusMonths(5));

        runFrom(TODAY, TODAY.plusDays(2));

        assertThat(chargesOf(dora)).isEmpty();
        assertThat(planOf(dora)).satisfies(plan -> {
            assertThat(plan.getType()).isEqualTo(SubscriptionType.PREMIUM);
            assertThat(plan.getExpiryOn()).isEqualTo(TODAY.plusDays(3).atStartOfDay());
        });

        runFrom(TODAY.plusDays(3), TODAY.plusDays(5));

        assertThat(chargesOf(dora)).as("not for the months before").hasSize(1);
        assertThat(planOf(dora).getExpiryOn()).isEqualTo(TODAY.plusDays(3).plusMonths(1).atStartOfDay());
    }

    @Test
    @DisplayName("If the application was down when they should have been told, the day moves")
    void whenTheyAreToldLate_thenTheyStillHaveThreeDays() {
        job.run(day.minusDays(1));
        runFrom(day, day.plusDays(1));

        assertThat(chargesOf(dora)).isEmpty();
        assertThat(planOf(dora).getExpiryOn()).isEqualTo(day.plusDays(2).atStartOfDay());

        job.run(day.plusDays(2));

        assertThat(chargesOf(dora)).hasSize(1);
    }

    @Test
    @DisplayName("Nobody pays for the days on which the application was down")
    void whenItIsPaidLate_thenTheMonthBeginsOnThatDay() {
        job.run(day.minusDays(3));

        job.run(day.plusMonths(4));

        assertThat(chargesOf(dora)).hasSize(1);
        assertThat(planOf(dora).getExpiryOn()).isEqualTo(day.plusMonths(4).plusMonths(1).atStartOfDay());
    }

    @Test
    @DisplayName("When the price of a plan has changed, they are told the new one before they pay it")
    void whenThePriceHasChanged_thenTheNewOneCountsFromTheNoticeOn() {
        change(dora, "update subscription set price = 9.99");

        job.run(day.minusDays(3));
        assertThat(renewalService.getNextPayment(planOf(dora)).price()).isEqualByComparingTo("19.99");

        job.run(day);
        assertThat(chargesOf(dora)).singleElement()
                .satisfies(payment -> assertThat(payment.getAmount()).isEqualByComparingTo("19.99"));
    }

    @Test
    @DisplayName("Without enough money the plan ends. The payment that failed says why")
    void whenThereIsNotEnough_thenThePlanEnds() {
        walletService.withdrawal(dora, walletOf(dora), new BigDecimal("40"), "Something else");

        runFrom(day.minusDays(3), day.plusDays(1));

        assertThat(chargesOf(dora)).singleElement().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo("Not enough funds");
        });
        assertThat(balanceOf(dora)).isEqualByComparingTo("10.00");
        assertOnStandard();
        assertThat(plansOf(dora).get(1).getStatus()).isEqualTo(SubscriptionStatus.TERMINATED);
    }

    @Test
    void whenTheMainWalletIsFrozen_thenThePlanEnds() {
        walletService.setFrozen(dora, walletOf(dora), true);

        runFrom(day.minusDays(3), day);

        assertThat(chargesOf(dora)).singleElement()
                .satisfies(payment -> assertThat(payment.getFailureReason()).isEqualTo("Inactive wallet"));
        assertThat(balanceOf(dora)).isEqualByComparingTo("50.00");
        assertOnStandard();
    }

    @Test
    @DisplayName("With the renewal off the plan is kept until its day, then it ends without a charge")
    void whenTheRenewalIsOff_thenThePlanEndsOnItsDay() {
        renewalService.setRenewal(dora, false);

        runFrom(day.minusDays(3), day.minusDays(1));
        assertThat(planOf(dora).getType()).isEqualTo(SubscriptionType.PREMIUM);

        runFrom(day, day.plusDays(1));

        assertThat(chargesOf(dora)).isEmpty();
        assertThat(balanceOf(dora)).isEqualByComparingTo("50.00");
        assertOnStandard();
        assertThat(plansOf(dora).get(1).getStatus()).isEqualTo(SubscriptionStatus.COMPLETED);
        assertThat(renewalService.findDue(day.plusYears(1))).as("it is over").isEmpty();
    }

    @Test
    @DisplayName("If the application was down on its last day, the plan was there until it ended")
    void whenItEndsLate_thenThatIsItsLastDay() {
        renewalService.setRenewal(dora, false);
        job.run(day.minusDays(3));

        job.run(day.plusDays(4));

        assertOnStandard();
        assertThat(plansOf(dora).get(1).getExpiryOn()).isEqualTo(day.plusDays(4).atStartOfDay());
    }

    @Test
    void whenTheRenewalIsTurnedOnAgain_thenThePlanGoesOn() {
        renewalService.setRenewal(dora, false);
        runFrom(day.minusDays(3), day.minusDays(1));

        renewalService.setRenewal(dora, true);
        job.run(day);

        assertThat(chargesOf(dora)).hasSize(1);
        assertThat(planOf(dora).getType()).isEqualTo(SubscriptionType.PREMIUM);
    }

    @Test
    @DisplayName("A yearly plan ends after its year unless its owner wants it to go on")
    void whenAYearlyPlanIsToGoOn_thenItCostsTheYearlyPrice() {
        walletService.topUp(dora, walletOf(dora), new BigDecimal("400"));
        switchTo(SubscriptionType.PREMIUM, SubscriptionPeriod.YEARLY);
        assertThat(planOf(dora).isRenewalAllowed()).isFalse();
        LocalDate over = planOf(dora).getExpiryOn().toLocalDate();

        renewalService.setRenewal(dora, true);
        runFrom(over.minusDays(3), over);

        assertThat(chargesOf(dora)).singleElement()
                .satisfies(payment -> assertThat(payment.getAmount()).isEqualByComparingTo("199.99"));
        assertThat(planOf(dora).getExpiryOn()).isEqualTo(over.plusYears(1).atStartOfDay());
    }

    @Test
    void whenThePlanIsFree_thenItNeverEnds() {
        User emil = register("emil2026");

        job.run(TODAY.plusYears(2));

        assertThat(plansOf(emil)).hasSize(1);
        assertThat(balanceOf(emil)).isEqualByComparingTo("20.00");
        assertThat(renewalService.findDue(TODAY.plusYears(2))).as("there is nothing to tell either")
                .doesNotContain(planOf(emil).getId());
        assertThatThrownBy(() -> renewalService.setRenewal(emil, true)).isInstanceOf(RejectedException.class);
    }

    @Test
    @DisplayName("Nobody is charged who cannot log in. When they can again, they are told first")
    void whenTheAccountIsDeactivated_thenNothingHappens_untilItIsActiveAgain() {
        job.run(day.minusDays(3));
        userService.switchStatus(dora.getId());

        runFrom(day.minusDays(2), day.plusDays(30));

        assertThat(chargesOf(dora)).isEmpty();
        assertThat(planOf(dora).getType()).isEqualTo(SubscriptionType.PREMIUM);

        userService.switchStatus(dora.getId());
        LocalDate back = day.plusDays(31);
        runFrom(back, back.plusDays(2));
        assertThat(chargesOf(dora)).isEmpty();

        job.run(back.plusDays(3));
        assertThat(chargesOf(dora)).hasSize(1);
    }

    @Test
    @DisplayName("Switched after the job has looked for what is due: the old plan is not paid again")
    void whenItIsSwitchedInTheMeantime_thenNothingIsCharged() {
        job.run(day.minusDays(3));
        List<UUID> due = renewalService.findDue(day);
        assertThat(due).containsExactly(planOf(dora).getId());

        switchTo(SubscriptionType.DEFAULT, SubscriptionPeriod.MONTHLY);
        LocalDateTime ended = plansOf(dora).get(1).getExpiryOn();
        due.forEach(id -> renewalService.bringUpToDate(id, day));

        assertThat(chargesOf(dora)).isEmpty();
        assertOnStandard();
        assertThat(plansOf(dora).get(1).getExpiryOn()).as("it ended when it was switched").isEqualTo(ended);
    }

    @Test
    @DisplayName("Renewed after another run has looked for what is due: that one leaves it as it is")
    void whenItIsRenewedInTheMeantime_thenItStaysAsItIs() {
        job.run(day.minusDays(3));
        UUID plan = planOf(dora).getId();

        renewalService.bringUpToDate(plan, day);
        renewalService.bringUpToDate(plan, day);

        assertThat(chargesOf(dora)).hasSize(1);
        assertThat(planOf(dora).getExpiryOn()).isEqualTo(day.plusMonths(1).atStartOfDay());
    }

    @Test
    void whenTwoJobsRunAtTheSameMoment_thenItIsPaidOnce() throws Exception {
        job.run(day.minusDays(3));

        atOnce(List.of(() -> run(day), () -> run(day), () -> run(day), () -> run(day)));

        assertThat(chargesOf(dora)).hasSize(1);
        assertThat(balanceOf(dora)).isEqualByComparingTo("30.01");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    @DisplayName("Switching to another plan while the old one is renewed never leaves two active plans")
    void whenItIsSwitchedAtTheSameMoment_thenThereIsOnePlan(int round) throws Exception {
        job.run(day.minusDays(3));

        atOnce(List.of(() -> run(day), () -> {
            switchTo(SubscriptionType.DEFAULT, SubscriptionPeriod.MONTHLY);
            return true;
        }));

        assertOnStandard();
        assertThat(balanceOf(dora)).as("paid at most once")
                .isIn(new BigDecimal("50.00"), new BigDecimal("30.01"));
    }

    private boolean run(LocalDate today) {
        job.run(today);
        return true;
    }

    @Test
    @DisplayName("It is paid from the main wallet, also if that has another currency")
    void whenTheMainWalletIsInDollars_thenItIsPaidInDollars() {
        Wallet dollars = walletService.open(userService.getById(dora.getId()), "Dollars", Currency.getInstance("USD"));
        walletService.topUp(dora, dollars.getId(), new BigDecimal("100"));
        walletService.makeMain(dora, dollars.getId());

        runFrom(day.minusDays(3), day);

        assertThat(chargesOf(dora)).singleElement().satisfies(payment -> {
            assertThat(payment.getSender()).isEqualTo(dollars.getId().toString());
            assertThat(payment.getCurrency()).isEqualTo(Currency.getInstance("USD"));
            assertThat(payment.getConversion().amount()).isEqualByComparingTo("19.99");
            assertThat(payment.getCategory()).isEqualTo(TransactionCategory.SUBSCRIPTION);
        });
    }

    @Test
    @DisplayName("Something unexpected with one plan does not stop the others")
    void whenOneOfThemCannotBeRenewed_thenTheOthersGoOn() {
        User emil = register("emil2026");
        walletService.topUp(emil, walletOf(emil), new BigDecimal("30"));
        subscriptionService.upgrade(emil, UpgradeRequest.builder()
                .period(SubscriptionPeriod.MONTHLY).walletId(walletOf(emil)).build(), SubscriptionType.PREMIUM);
        job.run(day.minusDays(3));
        change(dora, "update wallet set currency = 'XXX'");

        job.run(day);

        assertThat(chargesOf(emil)).hasSize(1);
        assertThat(planOf(dora).getExpiryOn()).as("still due").isEqualTo(day.atStartOfDay());
    }
}
