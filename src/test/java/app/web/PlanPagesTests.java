package app.web;

import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionStatus;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.UpgradeRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** What the pages say about the plan somebody has, and how long it goes on. */
public class PlanPagesTests extends SignedInPages {

    private static final LocalDate TODAY = LocalDate.now();

    /** The last day of a month that is paid for today. */
    private static final LocalDate DAY = SubscriptionPeriod.MONTHLY.after(TODAY);

    @Autowired
    private PlanRenewalService renewalService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private ViewFormat format;

    /** On Premium, with €20.00 left. */
    private User anna;

    @BeforeEach
    void setUp() {
        anna = switchTo(SubscriptionType.PREMIUM, register("anna2026"));
    }

    private static MockHttpServletRequestBuilder renewal(boolean on) {
        return put("/subscriptions/renewal").param("on", String.valueOf(on));
    }

    private static MockHttpServletRequestBuilder choose(String plan) {
        return post("/subscriptions").param("subscriptionType", plan);
    }

    private Subscription planOf(User user) {
        return reload(user).getSubscriptions().get(0);
    }

    private void renewOn(LocalDate day) {
        renewalService.bringUpToDate(planOf(anna).getId(), day.minusDays(3));
        renewalService.bringUpToDate(planOf(anna).getId(), day);
    }

    @Test
    @DisplayName("The page says when the plan is paid again, how much it costs and which wallet pays")
    void whenThePlanGoesOn_thenThePagesSayWhenItIsPaidAgain() throws Exception {
        assertThat(page("/subscriptions", anna)).containsSubsequence("Your Premium plan", "Turn off renewal",
                "Renews on " + format.date(DAY) + ".", "€19.99 will be taken from Vault Zero.")
                .doesNotContain("Turn on renewal", "or the plan ends");
        assertThat(page("/home", anna)).contains("€19.99 a month, renews on " + format.date(DAY));
    }

    @Test
    void whenTheRenewalIsTurnedOff_thenThePlanEndsOnItsLastDay_untilItIsTurnedOnAgain() throws Exception {
        String off = sendAndFollow(renewal(false), anna);

        assertThat(planOf(anna).isRenewalAllowed()).isFalse();
        assertThat(off).contains("Your Premium plan is not paid again. You keep it until " + format.date(DAY) + ".");
        assertThat(off).containsSubsequence("Your Premium plan", "name=\"on\" value=\"true\"", "Turn on renewal",
                "Ends on " + format.date(DAY) + ".", "You have the Standard plan from then on.")
                .doesNotContain("Turn off renewal", "will be taken from");
        assertThat(page("/home", anna)).contains("€19.99 a month, ends on " + format.date(DAY));

        String on = sendAndFollow(renewal(true), anna);

        assertThat(planOf(anna).isRenewalAllowed()).isTrue();
        assertThat(on).contains("Your Premium plan is paid again on " + format.date(DAY) + ".")
                .containsSubsequence("name=\"on\" value=\"false\"", "Turn off renewal");
    }

    @Test
    @DisplayName("A free plan has no last day and nothing to turn off")
    void whenThePlanIsFree_thenThereIsNothingAboutARenewal() throws Exception {
        User boris = register("boris99");

        assertThat(page("/subscriptions", boris)).doesNotContain("Renews on", "Ends on", "/subscriptions/renewal");
        assertThat(page("/home", boris)).contains(">Free<").doesNotContain("renews on");
        assertThat(sendAndFollow(renewal(false), boris)).contains("Your plan is free, so it just goes on.");
        assertThat(planOf(boris).isRenewalAllowed()).isTrue();
    }

    @Test
    void whenThereIsTooLittleInTheMainWallet_thenThePageSaysWhatToDo() throws Exception {
        walletService.withdrawal(anna, walletOf(anna).getId(), new BigDecimal("0.02"), "Something else");
        forget();

        assertThat(page("/subscriptions", anna))
                .contains("There is only €19.98 in Vault Zero. Add money until then, or the plan ends.");

        send(renewal(false), anna);
        assertThat(page("/subscriptions", anna)).doesNotContain("There is only");
    }

    @Test
    void whenTheMainWalletIsFrozen_thenThePageSaysWhatToDo() throws Exception {
        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        forget();

        assertThat(page("/subscriptions", anna))
                .contains("Vault Zero is frozen. Unfreeze it until then, or the plan ends.")
                .doesNotContain("There is only");
    }

    @Test
    @DisplayName("In another currency it says what that is today")
    void whenTheMainWalletIsInDollars_thenThePageSaysHowManyDollarsItTakes() throws Exception {
        Wallet dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD"));
        walletService.topUp(anna, dollars.getId(), new BigDecimal("21.37"));
        walletService.makeMain(anna, dollars.getId());
        forget();

        assertThat(page("/subscriptions", anna)).contains(
                "€19.99 will be taken from Dollars, at today’s rate that is $21.38.",
                "There is only $21.37 in Dollars.");
    }

    @Test
    @DisplayName("A smaller plan can be chosen just as well, but only a larger one is recommended")
    void whenThePlansAreShown_thenTheWayBackIsQuieterThanAnUpgrade() throws Exception {
        assertThat(page("/subscriptions", anna)).containsPattern(button("button button-soft", "DEFAULT"))
                .containsPattern(button("button", "ULTIMATE"));

        assertThat(page("/subscriptions", switchTo(SubscriptionType.ULTIMATE, anna)))
                .containsPattern(button("button button-soft", "DEFAULT"))
                .containsPattern(button("button button-soft", "PREMIUM"));
    }

    private static String button(String look, String plan) {
        return "class=\"" + look + "\" type=\"button\" data-open=\"plan-" + plan + "\"";
    }

    @Test
    @DisplayName("Switching to the free plan ends the other one at once, so the dialog names the way to keep it")
    void whenSwitchingToTheFreePlan_thenTheDialogSaysHowToKeepThePlanUntilItsLastDay() throws Exception {
        String advice = "To keep it until " + format.date(DAY) + ", turn off its renewal instead.";

        assertThat(page("/subscriptions", anna)).containsOnlyOnce(advice);
        assertThat(sendAndFollow(renewal(false), anna)).doesNotContain(advice)
                .containsOnlyOnce("You could keep it until " + format.date(DAY) + ".");
        assertThat(page("/subscriptions", register("boris99"))).doesNotContain("keep it until");
    }

    @Test
    @DisplayName("It costs nothing, so it needs no wallet and leaves no payment of €0.00 behind")
    void whenSomebodyReturnsToTheFreePlan_thenTheyHaveItAtOnce() throws Exception {
        walletService.setFrozen(anna, walletOf(anna).getId(), true);
        forget();
        String dialog = page("/subscriptions", anna).split("id=\"plan-DEFAULT\"")[1].split("</dialog>")[0];
        assertThat(dialog).contains("Switch to Standard", "value=\"DEFAULT\"").doesNotContain("Pay from", "<select");
        int payments = transactionService.getAllByUserId(anna.getId()).size();

        assertThat(sendAndFollow(choose("DEFAULT"), anna)).contains("You have the Standard plan now.")
                .doesNotContain("Your Premium plan");

        assertThat(planOf(anna).getType()).isEqualTo(SubscriptionType.DEFAULT);
        assertThat(reload(anna).getSubscriptions()).extracting(Subscription::getStatus).containsExactly(
                SubscriptionStatus.ACTIVE, SubscriptionStatus.COMPLETED, SubscriptionStatus.COMPLETED);
        assertThat(transactionService.getAllByUserId(anna.getId())).hasSize(payments);
        assertThat(sendAndFollow(choose("DEFAULT"), anna)).contains("You have the Standard plan already.");
        assertThat(reload(anna).getSubscriptions()).hasSize(3);
    }

    @Test
    @DisplayName("The other one may end in the moment between opening the page and pressing the button")
    void whenThePlanIsJustChanging_thenThePageSaysSo() throws Exception {
        Subscription plan = planOf(anna);
        plan.setStatus(SubscriptionStatus.TERMINATED);
        forget();

        MvcResult answer = send(choose("ULTIMATE").param("period", "MONTHLY")
                .param("walletId", walletOf(anna).getId().toString()), anna);

        assertThat(answer.getResponse().getStatus()).isEqualTo(200);
        assertThat(answer.getResponse().getContentAsString())
                .contains("Your plan has just changed. Nothing was charged.");
        assertThat(sendAndFollow(choose("DEFAULT"), anna))
                .contains("Your plan has just changed. Nothing was charged.");
    }

    @Test
    void whenAPlanIsPaidByTheYear_thenThePageOpensWithTheYearlyPrices() throws Exception {
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("500"));
        subscriptionService.upgrade(anna, UpgradeRequest.builder().period(SubscriptionPeriod.YEARLY)
                .walletId(walletOf(anna).getId()).build(), SubscriptionType.PREMIUM);
        forget();

        assertThat(page("/subscriptions", anna)).contains("€499.99", "Ends on " + format.date(TODAY.plusYears(1)) + ".");
        assertThat(page("/subscriptions?period=MONTHLY", anna)).contains("€49.99", "Ends on");

        subscriptionService.upgrade(reload(anna), UpgradeRequest.builder().period(SubscriptionPeriod.YEARLY)
                .walletId(walletOf(anna).getId()).build(), SubscriptionType.DEFAULT);
        forget();

        assertThat(page("/subscriptions", anna)).as("a free plan has no period").contains("€49.99");
    }

    @Test
    @DisplayName("The current plan has not ended yet, and one that was not paid says so")
    void whenPlansHaveEnded_thenTheHistorySaysWhenAndWhy() throws Exception {
        assertThat(page("/subscriptions/history", anna)).containsSubsequence(
                "Premium", "Since " + format.date(TODAY), "Current plan",
                "Standard", format.date(TODAY) + " to " + format.date(TODAY), "Ended");

        walletService.withdrawal(anna, walletOf(anna).getId(), new BigDecimal("20"), "Something else");
        renewOn(DAY);
        forget();

        assertThat(page("/subscriptions/history", anna)).containsSubsequence(
                "Standard", "Since " + format.date(TODAY), "Current plan",
                "Premium", format.date(TODAY) + " to " + format.date(DAY), "Ended, not paid",
                "Standard", "Ended<");
    }
}
