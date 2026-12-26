package app.web;

import app.pocket.model.Pocket;
import app.pocket.model.SavingPlan;
import app.pocket.service.PocketService;
import app.schedule.model.Frequency;
import app.subscription.model.SubscriptionType;
import app.user.model.User;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@DisplayName("Saving regularly, on the page of the pockets")
class SavingPagesTests extends SignedInPages {

    private static final LocalDate TODAY = LocalDate.now();

    private static final LocalDate TOMORROW = TODAY.plusDays(1);

    @Autowired
    private PocketService pocketService;

    @Autowired
    private ViewFormat format;

    /** With €20.00 in Vault Zero. */
    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
    }

    private Pocket create(String name, String target, String date) throws Exception {
        send(post("/pockets").param("name", name).param("wallet", walletOf(anna).getId().toString())
                .param("targetAmount", target).param("targetDate", date), anna);
        return pocket(name);
    }

    private Pocket pocket(String name) {
        forget();
        return pocketService.getAll(anna.getId()).stream()
                .filter(pocket -> pocket.getName().equals(name)).findFirst().orElseThrow();
    }

    private static MockHttpServletRequestBuilder save(Pocket pocket, String amount, String frequency, Object firstDay) {
        return put("/pockets/" + pocket.getId() + "/saving").param("amount", amount)
                .param("frequency", frequency).param("firstDay", firstDay.toString());
    }

    private static MockHttpServletRequestBuilder paused(Pocket pocket, boolean paused) {
        return patch("/pockets/" + pocket.getId() + "/saving").param("paused", String.valueOf(paused));
    }

    private static MockHttpServletRequestBuilder stop(Pocket pocket) {
        return delete("/pockets/" + pocket.getId() + "/saving");
    }

    /** On one line, because a tag in a template can go over several. */
    private static String flat(String html) {
        return html.replaceAll("\\s+", " ");
    }

    private String pageOfPockets() throws Exception {
        return flat(page("/pockets", anna));
    }

    /* ---------------------------------------------------------------- set up */

    @Test
    @DisplayName("The form suggests what the target takes in a month")
    void whenNothingIsSavedRegularly_thenItCanBeSetUp() throws Exception {
        Pocket pocket = create("Holiday", "600", TODAY.plusYears(1).toString());
        String dialog = "save-" + pocket.getId();

        assertThat(pageOfPockets()).contains("Save regularly", "data-open=\"" + dialog + "\"", ">Set up</button>",
                "Save regularly into Holiday", "id=\"" + dialog + "-amount\" name=\"amount\" value=\"50.00\"",
                "<option value=\"MONTHLY\" selected=\"selected\">Every month</option>", "value=\"" + TOMORROW + "\"",
                "Start saving", "It is taken from Vault Zero shortly after midnight.")
                .doesNotContain(">Change</button>", ">Pause</button>", "Stop saving regularly", "ONCE", "At this pace");
    }

    @Test
    void whenItIsSetUp_thenThePageSaysHowMuch_whenNext_andWhenTheTargetIsReached() throws Exception {
        Pocket pocket = create("Holiday", "600", "");

        String html = flat(sendAndFollow(save(pocket, "50", "MONTHLY", TOMORROW), anna));

        assertThat(html).contains(
                "€50.00 goes into Holiday every month, from " + format.date(TOMORROW) + " on.",
                "€50.00 every month",
                "Next on %s. At this pace you reach your target on %s.".formatted(
                        format.date(TOMORROW), format.date(TOMORROW.plusMonths(11))),
                ">Change</button>", ">Pause</button>", "Stop saving regularly", "Save changes")
                .doesNotContain("Set up", "Start saving", ">Resume</button>");
        assertThat(pocket("Holiday").getSaving()).isEqualTo(
                new SavingPlan(new BigDecimal("50.00"), Frequency.MONTHLY, TOMORROW, TOMORROW));
        assertThat(walletOf(reload(anna)).getBalance()).as("Nothing moves today").isEqualByComparingTo("20.00");
    }

    @Test
    void whenThereIsNoTarget_thenOnlyTheNextDateIsKnown() throws Exception {
        Pocket pocket = create("Rainy day", "", "");

        assertThat(flat(sendAndFollow(save(pocket, "2.50", "WEEKLY", TOMORROW), anna)))
                .contains("€2.50 every week", "Next on %s.".formatted(format.date(TOMORROW)))
                .doesNotContain("At this pace");
    }

    @Test
    void whenTheTargetTakesTooLong_thenItSaysSo() throws Exception {
        Pocket pocket = create("Castle", "999999999.99", "");

        assertThat(flat(sendAndFollow(save(pocket, "0.01", "WEEKLY", TOMORROW), anna)))
                .contains("At this pace your target is more than 30 years away.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|MONTHLY|2049-01-01|Enter an amount",
            "0|MONTHLY|2049-01-01|Enter an amount above zero",
            "-5|MONTHLY|2049-01-01|Enter an amount above zero",
            "0.005|MONTHLY|2049-01-01|two decimals",
            "abc|MONTHLY|2049-01-01|Enter an amount like 12.50",
            "5|''|2049-01-01|Choose how often",
            // This is a question of moving money by hand
            "5|ONCE|2049-01-01|Choose how often",
            "5|DAILY|2049-01-01|Choose how often",
            "5|WEEKLY|''|Choose a day",
            "5|WEEKLY|soon|Enter a date",
            "5|WEEKLY|2020-01-01|Choose a day from tomorrow on",
            "5|WEEKLY|2206-01-01|Choose a day in the next 30 years"
    })
    void whenSomethingMakesNoSense_thenTheDialogOpensAgainAndSaysWhat(String amount, String frequency, String firstDay,
                                                                      String reason) throws Exception {
        Pocket pocket = create("Holiday", "600", "");

        String html = sendAndFollow(save(pocket, amount, frequency, firstDay), anna);

        assertThat(html).contains(reason, "data-open-now=\"true\"");
        assertThat(pocket("Holiday").getSaving()).isNull();
    }

    @Test
    void whenItIsToBeginToday_thenThatIsTooLate_andNothingIsLost() throws Exception {
        Pocket pocket = create("Holiday", "600", "");

        assertThat(flat(sendAndFollow(save(pocket, "12.34", "WEEKLY", TODAY), anna)))
                .contains("Choose a day from tomorrow on", "value=\"12.34\"", "value=\"" + TODAY + "\"",
                        "<option value=\"WEEKLY\" selected=\"selected\">Every week</option>");
    }

    /* ------------------------------------------------------ change, pause, stop */

    @Test
    @DisplayName("Another amount changes nothing about the dates: the 31st stays the 31st")
    void whenOnlyTheAmountIsChanged_thenTheDatesStay() throws Exception {
        Pocket pocket = create("Holiday", "", "");
        LocalDate begun = LocalDate.of(2025, 12, 31);
        LocalDate next = Frequency.MONTHLY.after(begun, TODAY);
        pocket.setSaving(new SavingPlan(new BigDecimal("5.00"), Frequency.MONTHLY, begun, next));

        assertThat(pageOfPockets()).contains("Next on " + format.date(next), "value=\"" + next + "\"");

        send(save(pocket, "7", "MONTHLY", next), anna);
        assertThat(pocket("Holiday").getSaving())
                .isEqualTo(new SavingPlan(new BigDecimal("7.00"), Frequency.MONTHLY, begun, next));

        send(save(pocket, "7", "WEEKLY", next), anna);
        assertThat(pocket("Holiday").getSaving())
                .isEqualTo(new SavingPlan(new BigDecimal("7.00"), Frequency.WEEKLY, next, next));

        LocalDate later = next.plusDays(3);
        send(save(pocket, "7", "WEEKLY", later), anna);
        assertThat(pocket("Holiday").getSaving())
                .isEqualTo(new SavingPlan(new BigDecimal("7.00"), Frequency.WEEKLY, later, later));
    }

    @Test
    void whenItIsPaused_thenThePageSaysSo_andItCanGoOn() throws Exception {
        Pocket pocket = create("Holiday", "600", "");
        send(save(pocket, "5", "WEEKLY", TOMORROW), anna);

        String html = flat(sendAndFollow(paused(pocket, true), anna));

        assertThat(html).contains("Regular saving into Holiday is paused.", "€5.00 every week",
                "Paused. Nothing goes in here until you resume it.", ">Resume</button>",
                // Where it would go on
                "value=\"" + TOMORROW + "\"")
                .doesNotContain("Next on " + format.date(TOMORROW), "At this pace", ">Pause</button>");
        assertThat(pocket("Holiday").getSaving().isPaused()).isTrue();

        html = flat(sendAndFollow(paused(pocket, false), anna));

        assertThat(html).contains("€5.00 goes into Holiday every week, from " + format.date(TOMORROW) + " on.",
                "Next on " + format.date(TOMORROW), ">Pause</button>");
        assertThat(pocket("Holiday").getSaving().isPaused()).isFalse();
    }

    @Test
    void whenItIsChangedWhilePaused_thenItGoesOn() throws Exception {
        Pocket pocket = create("Holiday", "600", "");
        send(save(pocket, "5", "WEEKLY", TOMORROW), anna);
        send(paused(pocket, true), anna);

        assertThat(flat(sendAndFollow(save(pocket, "6", "WEEKLY", TOMORROW), anna)))
                .contains("€6.00 goes into Holiday every week", "Next on " + format.date(TOMORROW));
    }

    @Test
    void whenItIsStopped_thenItCanBeSetUpAgain() throws Exception {
        Pocket pocket = create("Holiday", "600", "");
        send(save(pocket, "5", "WEEKLY", TOMORROW), anna);

        assertThat(flat(sendAndFollow(stop(pocket), anna)))
                .contains("Nothing more goes into Holiday by itself.", ">Set up</button>").doesNotContain("every week,");
        assertThat(pocket("Holiday").getSaving()).isNull();

        // From another tab that was still open
        assertThat(flat(sendAndFollow(stop(pocket), anna))).contains("Nothing more goes into Holiday by itself.");
        assertThat(flat(sendAndFollow(paused(pocket, false), anna)))
                .contains("Nothing is put into Holiday regularly.");
    }

    @Test
    @DisplayName("With the target reached there is nothing to save for")
    void whenTheTargetIsReached_thenThereIsNothingToSetUp() throws Exception {
        Pocket pocket = create("Gift", "10", "");
        send(save(pocket, "5", "WEEKLY", TOMORROW), anna);
        send(post("/pockets/" + pocket.getId() + "/deposits").param("amount", "10"), anna);

        assertThat(pageOfPockets()).contains("You have reached your target.")
                .doesNotContain("Save regularly", "every week", "id=\"save-");
        assertThat(flat(sendAndFollow(save(pocket, "5", "WEEKLY", TOMORROW), anna)))
                .contains("Gift has reached its target. Raise the target first.");
        assertThat(pocket("Gift").getSaving()).isNull();
    }

    @Test
    @DisplayName("Nothing moves now, so a frozen wallet does not matter")
    void whenTheWalletIsFrozen_thenThePlanCanStillBeChanged() throws Exception {
        Pocket pocket = create("Holiday", "600", "");
        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        assertThat(flat(sendAndFollow(save(pocket, "5", "WEEKLY", TOMORROW), anna)))
                .contains("Vault Zero is frozen, so the money stays where it is.", "€5.00 every week", ">Change</button>");
        assertThat(flat(sendAndFollow(paused(pocket, true), anna))).contains("Regular saving into Holiday is paused.");
        assertThat(flat(sendAndFollow(stop(pocket), anna))).contains("Nothing more goes into Holiday by itself.");
    }

    @Test
    void whenTheWalletIsInDollars_thenSoIsTheAmount() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID dollars = walletService.open(anna, "Dollars", Currency.getInstance("USD")).getId();
        send(post("/pockets").param("name", "New York").param("wallet", dollars.toString()), anna);

        assertThat(flat(sendAndFollow(save(pocket("New York"), "20", "MONTHLY", TOMORROW), anna)))
                .contains("$20.00 goes into New York every month", "$20.00 every month", "It is taken from Dollars");
    }

    @Test
    void whenANameHasMarkup_thenItIsShownAsItIs() throws Exception {
        Pocket pocket = create("<b>Mine</b>", "", "");

        String html = sendAndFollow(save(pocket, "5", "WEEKLY", TOMORROW), anna)
                + sendAndFollow(paused(pocket, true), anna) + sendAndFollow(stop(pocket), anna);

        assertThat(html).contains("Regular saving into &lt;b&gt;Mine&lt;/b&gt; is paused.").doesNotContain("<b>Mine");
    }

    @Test
    @DisplayName("Pockets of other users answer as if they did not exist")
    void whenItBelongsToSomebodyElse_thenItIsNotFound() throws Exception {
        Pocket pocket = create("Holiday", "600", "");
        send(save(pocket, "5", "WEEKLY", TOMORROW), anna);

        for (MockHttpServletRequestBuilder request : List.of(
                save(pocket, "1", "MONTHLY", TOMORROW), paused(pocket, true), stop(pocket))) {
            assertThat(send(request, boris).getResponse().getStatus()).isEqualTo(404);
        }

        assertThat(pocket("Holiday").getSaving()).isEqualTo(
                new SavingPlan(new BigDecimal("5.00"), Frequency.WEEKLY, TOMORROW, TOMORROW));
    }
}
