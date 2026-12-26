package app.web;

import app.job.ScheduledTransferJob;
import app.schedule.model.ScheduleEntry;
import app.schedule.model.ScheduledTransfer;
import app.schedule.repository.ScheduledTransferRepository;
import app.schedule.service.ScheduledTransferService;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Transfers that are made later, or again and again. */
public class SchedulePagesTests extends SignedInPages {

    private static final LocalDate TOMORROW = LocalDate.now().plusDays(1);

    @Autowired
    private ScheduledTransferService scheduleService;

    @Autowired
    private ScheduledTransferRepository scheduleRepository;

    @Autowired
    private ScheduledTransferJob job;

    @Autowired
    private TransactionService transactionService;

    /** All of them have €20.00 in Vault Zero. */
    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
    }

    private static MockHttpServletRequestBuilder schedule(String username, String amount, String frequency,
                                                          Object firstDay, Wallet from) {
        return post("/scheduled").param("username", username).param("amount", amount)
                .param("frequency", frequency).param("firstDay", firstDay.toString())
                .param("wallet", from.getId().toString());
    }

    private static MockHttpServletRequestBuilder paused(ScheduleEntry transfer, boolean paused) {
        return patch("/scheduled/" + transfer.id() + "/paused").param("paused", String.valueOf(paused));
    }

    private static MockHttpServletRequestBuilder remove(ScheduleEntry transfer) {
        return delete("/scheduled/" + transfer.id());
    }

    private ScheduleEntry comingUp(User user) {
        forget();
        List<ScheduleEntry> transfers = scheduleService.getComingUp(user.getId());
        assertThat(transfers).hasSize(1);
        return transfers.get(0);
    }

    private ScheduleEntry annaPaysBoris(String amount, String frequency) throws Exception {
        send(schedule("boris99", amount, frequency, TOMORROW, walletOf(anna)).param("note", "Rent"), anna);
        return comingUp(anna);
    }

    private String shown(LocalDate day) {
        return new app.web.view.ViewFormat().date(day);
    }

    /* ------------------------------------------------------------ scheduling */

    @Test
    void whenNothingIsScheduled_thenThePageSaysWhatItIsFor() throws Exception {
        assertThat(page("/scheduled", anna)).contains("Nothing scheduled", "data-open=\"new-schedule\"")
                .doesNotContain("Coming up", "Earlier");
    }

    @Test
    @DisplayName("Send, Requests and Scheduled are three tabs of the same place")
    void whenAPaymentPageIsOpened_thenTheOthersAreOneClickAway() throws Exception {
        for (String path : List.of("/transfers", "/requests", "/scheduled")) {
            assertThat(page(path, anna)).contains("href=\"/transfers\"", "href=\"/requests\"", "href=\"/scheduled\"");
        }
    }

    @Test
    @DisplayName("A monthly transfer is listed with its next date and moves no money yet")
    void whenATransferIsScheduled_thenItIsComingUp() throws Exception {
        String html = sendAndFollow(schedule(" boris99 ", "12.50", "MONTHLY", TOMORROW, walletOf(anna))
                .param("note", " Rent "), anna);

        assertThat(html).contains("€12.50 goes to boris99 every month, first on " + shown(TOMORROW) + ".",
                "Coming up", "Every month, next on " + shown(TOMORROW), "“Rent”", ">Pause<", ">Delete<");
        assertThat(page("/scheduled", boris)).contains("Nothing scheduled");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
        assertThat(transactionService.getLatestByUserId(anna.getId(), 5)).isEmpty();
    }

    @Test
    void whenItIsOnlyOnce_thenItCannotBePaused() throws Exception {
        String html = sendAndFollow(schedule("boris99", "12.50", "ONCE", TOMORROW, walletOf(anna)), anna);

        assertThat(html).contains("€12.50 goes to boris99 on " + shown(TOMORROW) + ".", "Once, on " + shown(TOMORROW),
                ">Delete<").doesNotContain(">Pause<");
        assertThat(sendAndFollow(paused(comingUp(anna), true), anna)).contains("cannot be paused");
        assertThat(comingUp(anna).paused()).isFalse();
    }

    @Test
    @DisplayName("More than there is in the wallet is fine: it only has to be there on the day")
    void whenThereIsNotEnoughYet_thenItCanStillBeScheduled() throws Exception {
        assertThat(sendAndFollow(schedule("boris99", "500", "MONTHLY", TOMORROW, walletOf(anna)), anna))
                .contains("€500.00 goes to boris99 every month");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "nobody|12.50|MONTHLY|2049-01-31|Nobody here is called nobody. Check the spelling.",
            "anna2026|12.50|MONTHLY|2049-01-31|This is your own username.",
            "'  '|12.50|MONTHLY|2049-01-31|Enter the username",
            "boris99|0|MONTHLY|2049-01-31|Enter an amount above zero",
            "boris99|1e5|MONTHLY|2049-01-31|Enter an amount like 12.50",
            "boris99|12.50|DAILY|2049-01-31|Choose how often",
            "boris99|12.50|''|2049-01-31|Choose how often",
            "boris99|12.50|MONTHLY|''|Choose a day",
            "boris99|12.50|MONTHLY|31.01.2049|Enter a date",
            "boris99|12.50|MONTHLY|2026-12-24|Choose a day from tomorrow on"
    })
    void whenSomethingMakesNoSense_thenTheDialogOpensAgainAndSaysWhat(String username, String amount, String frequency,
                                                                      String day, String reason) throws Exception {
        assertThat(sendAndFollow(schedule(username, amount, frequency, day, walletOf(anna)), anna))
                .contains(reason, "data-open-now=\"true\"");
        assertThat(scheduleRepository.count()).isZero();
    }

    @Test
    void whenItIsForToday_thenThePersonIsToldToSendItNow() throws Exception {
        assertThat(sendAndFollow(schedule("boris99", "5", "ONCE", LocalDate.now(), walletOf(anna)), anna))
                .contains("Choose a day from tomorrow on");
    }

    @Test
    void whenTheWalletCannotBeUsed_thenNothingIsScheduled() throws Exception {
        assertThat(sendAndFollow(post("/scheduled").param("username", "boris99").param("amount", "5")
                .param("frequency", "ONCE").param("firstDay", TOMORROW.toString()), anna)).contains("Choose a wallet");
        assertThat(send(schedule("boris99", "5", "ONCE", TOMORROW, walletOf(boris)), anna).getResponse().getStatus())
                .isEqualTo(404);

        walletService.setFrozen(anna, walletOf(anna).getId(), true);

        assertThat(sendAndFollow(schedule("boris99", "5", "ONCE", TOMORROW, walletOf(anna)), anna))
                .contains("Vault Zero is frozen. Unfreeze it first.");
        assertThat(scheduleRepository.count()).isZero();
    }

    /* ----------------------------------------------- pausing, resuming, deleting */

    @Test
    void whenItIsPaused_thenItSaysSo_andGoesOnAfterwards() throws Exception {
        ScheduleEntry transfer = annaPaysBoris("5", "MONTHLY");

        assertThat(sendAndFollow(paused(transfer, true), anna)).contains("The transfers to boris99 are paused.",
                ">Paused<", ">Resume<").doesNotContain(">Pause<", "next on");
        assertThat(sendAndFollow(paused(transfer, false), anna)).contains(
                "The next transfer to boris99 is on " + shown(TOMORROW) + ".", ">Pause<").doesNotContain(">Paused<");
    }

    @Test
    @DisplayName("Dates that passed during the pause are skipped, not made up for")
    void whenThePauseWasLong_thenTheNextDateIsInTheFuture() throws Exception {
        ScheduleEntry transfer = annaPaysBoris("5", "WEEKLY");
        send(paused(transfer, true), anna);
        ScheduledTransfer old = scheduleRepository.findById(transfer.id()).orElseThrow();
        old.setFirstDay(TOMORROW.minusWeeks(5));
        old.setNextDate(TOMORROW.minusWeeks(3));
        forget();

        send(paused(transfer, false), anna);
        job.run(LocalDate.now());

        assertThat(comingUp(anna).nextDate()).isEqualTo(TOMORROW);
        assertThat(transactionService.getLatestByUserId(anna.getId(), 5)).isEmpty();
    }

    @Test
    void whenItIsDeleted_thenNothingIsPaidAnymore() throws Exception {
        ScheduleEntry transfer = annaPaysBoris("5", "MONTHLY");

        assertThat(sendAndFollow(remove(transfer), anna))
                .contains("The transfer to boris99 is no longer scheduled.", "Nothing scheduled");
        job.run(TOMORROW);

        assertThat(transactionService.getLatestByUserId(anna.getId(), 5)).isEmpty();
    }

    @Test
    void whenSomebodyElseTriesIt_thenTheTransferDoesNotExistForThem() throws Exception {
        ScheduleEntry transfer = annaPaysBoris("5", "MONTHLY");

        assertThat(send(paused(transfer, true), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(remove(transfer), boris).getResponse().getStatus()).isEqualTo(404);
        assertThat(comingUp(anna).paused()).isFalse();
    }

    @Test
    @DisplayName("The next one is on top, and those that are paused are at the end")
    void whenSeveralAreScheduled_thenTheyAreInTheOrderOfTheirDates() throws Exception {
        for (int days : List.of(5, 2, 9)) {
            send(schedule("boris99", String.valueOf(days), "WEEKLY", TOMORROW.plusDays(days), walletOf(anna)), anna);
        }
        forget();
        send(paused(scheduleService.getComingUp(anna.getId()).get(0), true), anna);

        assertThat(scheduleService.getComingUp(anna.getId())).extracting(entry -> entry.amount().intValue())
                .containsExactly(5, 9, 2);
    }

    /* --------------------------------------------------------------- the past */

    @Test
    void whenAPaymentWasMade_thenThePageLinksToIt() throws Exception {
        annaPaysBoris("5", "MONTHLY");
        job.run(TOMORROW);
        forget();

        String payment = transactionService.getLatestByUserId(anna.getId(), 1).get(0).getId().toString();
        assertThat(page("/scheduled", anna)).contains("href=\"/transactions/" + payment + "\"", "Last one sent on",
                "next on " + shown(TOMORROW.plusMonths(1))).doesNotContain("Earlier");
    }

    @Test
    void whenAPaymentFailed_thenThePageSaysWhy() throws Exception {
        annaPaysBoris("20.01", "MONTHLY");
        job.run(TOMORROW);
        forget();

        assertThat(page("/scheduled", anna)).contains("Last one failed on", "Not enough funds")
                .doesNotContain("Last one sent on");
    }

    @Test
    void whenAOneTimeTransferIsDone_thenItIsListedUnderEarlier() throws Exception {
        annaPaysBoris("5", "ONCE");
        job.run(TOMORROW);
        forget();

        assertThat(page("/scheduled", anna)).contains("Earlier", "boris99", "Sent on").doesNotContain("Coming up",
                ">Delete<");
        assertThat(page("/scheduled", boris)).contains("Nothing scheduled").doesNotContain("Earlier");
    }

    @Test
    void whenAOneTimeTransferFailed_thenItSaysWhy_andTheLatestIsOnTop() throws Exception {
        send(schedule("boris99", "5", "ONCE", TOMORROW, walletOf(anna)), anna);
        send(schedule("boris99", "20", "ONCE", TOMORROW.plusDays(1), walletOf(anna)), anna);
        job.run(TOMORROW);
        job.run(TOMORROW.plusDays(1));
        forget();

        assertThat(page("/scheduled", anna)).containsSubsequence("Earlier", "Not enough funds, ", "€20.00", "Failed",
                "Sent on ", "€5.00");
    }
}
