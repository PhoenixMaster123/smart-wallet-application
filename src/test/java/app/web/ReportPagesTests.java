package app.web;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.report.model.CountShare;
import app.report.model.PlatformReport;
import app.report.service.ReportService;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionStatus;
import app.transaction.repository.TransactionRepository;
import app.user.model.User;
import app.user.model.UserRole;
import app.user.repository.UserRepository;
import app.web.dto.CardRequest;
import app.web.dto.PocketRequest;
import app.web.dto.TransferRequest;
import app.web.view.ViewFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What an administrator sees about the whole platform. There may be other accounts in the
 * database, so the tests look at what has changed.
 */
public class ReportPagesTests extends SignedInPages {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private ReportService reportService;

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private PlanRenewalService renewalService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private ViewFormat format;

    private PlatformReport before;

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        before = report();
        anna = register("anna2026");
        boris = register("boris99");
    }

    private PlatformReport report() {
        forget();
        return reportService.create(TODAY);
    }

    private Transaction send(User from, User to, String amount) {
        return walletService.transfer(from, TransferRequest.builder().walletId(walletOf(from).getId())
                .recipientUsername(to.getUsername()).amount(new BigDecimal(amount)).build());
    }

    private Transaction buy(User user, String amount) {
        Card card = cardService.create(user, CardRequest.builder()
                .name("Online").wallet(walletOf(user).getId()).colour(CardColour.IRIS).build());
        return cardService.pay(user, card.getId(), Shop.CORNER_MARKET, new BigDecimal(amount));
    }

    private void moveTo(LocalDateTime moment, Transaction transaction) {
        Transaction stored = transactionRepository.findById(transaction.getId()).orElseThrow();
        stored.setCreatedOn(moment);
        transactionRepository.save(stored);
    }

    private static long countOf(String name, PlatformReport report) {
        return report.plans().stream().filter(plan -> plan.name().equals(name)).findFirst().orElseThrow().count();
    }

    @Test
    @DisplayName("Everybody is counted, those who were deactivated and the new ones apart")
    void whenPeopleRegister_thenTheyAreCounted() {
        User carla = register("carla77");
        carla.setActive(false);
        userRepository.save(carla);
        boris.setRole(UserRole.ADMIN);
        boris.setCreatedOn(TODAY.minusDays(29).atStartOfDay());
        userRepository.save(boris);
        anna.setCreatedOn(TODAY.minusDays(29).atStartOfDay().minusSeconds(1));
        userRepository.save(anna);

        PlatformReport after = report();

        assertThat(after.people().registered() - before.people().registered()).isEqualTo(3);
        assertThat(after.people().active() - before.people().active()).isEqualTo(2);
        assertThat(after.people().admins() - before.people().admins()).isEqualTo(1);
        assertThat(after.people().recent() - before.people().recent()).isEqualTo(2);
    }

    @Test
    @DisplayName("A transfer is one payment, and putting money aside is none")
    void whenPeopleUseTheirMoney_thenTheTotalsFollow() {
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("10"));
        Pocket pocket = pocketService.create(anna, PocketRequest.builder()
                .name("Holiday").wallet(walletOf(anna).getId()).build());
        pocketService.moveIn(anna, pocket.getId(), new BigDecimal("3"));
        send(anna, boris, "5");
        buy(anna, "4");
        assertThat(send(boris, anna, "500").getStatus()).isEqualTo(TransactionStatus.FAILED);

        PlatformReport after = report();

        assertThat(after.payments() - before.payments()).isEqualTo(3);
        assertThat(after.paid().subtract(before.paid())).isEqualByComparingTo("9.00");
        assertThat(after.failed() - before.failed()).isEqualTo(1);
        assertThat(after.reasons()).extracting(CountShare::name).contains("Not enough funds");
        // Both began with €20.00
        assertThat(after.held().subtract(before.held())).isEqualByComparingTo("46.00");
        assertThat(after.wallets() - before.wallets()).isEqualTo(2);
        assertThat(after.pockets() - before.pockets()).isEqualTo(1);
    }

    @Test
    void whenPaymentsAreOlderThanThirtyDays_thenTheyDoNotCount() {
        moveTo(TODAY.minusDays(29).atStartOfDay(), send(anna, boris, "5"));
        moveTo(TODAY.minusDays(29).atStartOfDay().minusSeconds(1), send(anna, boris, "7"));

        assertThat(report().paid().subtract(before.paid())).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("Older payments count with today's rate, as nobody has stored what they were worth")
    void whenAPaymentHasNoValueInEuros_thenItIsConverted() {
        Transaction older = transactionRepository.findById(send(anna, boris, "10").getId()).orElseThrow();
        older.setCurrency(Currency.getInstance("USD"));
        older.setEuros(null);
        transactionRepository.save(older);
        send(anna, boris, "1");

        // $10.00 are €9.35
        assertThat(report().paid().subtract(before.paid())).isEqualByComparingTo("10.35");
    }

    @Test
    void whenSomebodyChangesThePlan_thenOnlyTheNewOneCounts() {
        switchTo(SubscriptionType.PREMIUM, anna);

        PlatformReport after = report();

        assertThat(countOf("Premium", after) - countOf("Premium", before)).isEqualTo(1);
        assertThat(countOf("Standard", after) - countOf("Standard", before)).isEqualTo(1);
        assertThat(after.paidForPlans().subtract(before.paidForPlans())).isEqualByComparingTo("19.99");
    }

    @Test
    void whenAPlanIsRenewed_thenItIsStillOne_andBothPaymentsCount() {
        Subscription plan = switchTo(SubscriptionType.PREMIUM, anna).getSubscriptions().get(0);
        walletService.topUp(anna, walletOf(anna).getId(), new BigDecimal("50"));
        LocalDate day = plan.getExpiryOn().toLocalDate();

        renewalService.bringUpToDate(plan.getId(), day.minusDays(3));
        renewalService.bringUpToDate(plan.getId(), day);

        PlatformReport after = report();
        assertThat(countOf("Premium", after) - countOf("Premium", before)).isEqualTo(1);
        assertThat(after.paidForPlans().subtract(before.paidForPlans())).isEqualByComparingTo("39.98");
    }

    @Test
    @DisplayName("Every number on the page is the one from the database")
    void whenAnAdminOpensThePage_thenItShowsTheReport() throws Exception {
        switchTo(SubscriptionType.ULTIMATE, anna);
        buy(boris, "12.34");
        send(boris, anna, "5000");

        PlatformReport report = report();
        String page = page("/reports", anna, UserRole.ADMIN);

        assertThat(page).containsSubsequence(
                "Money held", format.euro(report.held()), ">" + report.wallets() + "<", ">" + report.pockets() + "<",
                "Euro (EUR)",
                "Last 8 weeks", "Show as a table",
                "Payments", format.euro(report.paid()), ">" + report.payments() + "<", ">" + report.failed() + " (",
                "Subscriptions", "€49.99", "Groceries", "€12.34");
        assertThat(page).containsSubsequence(
                "People", ">" + report.people().registered() + "<", ">" + report.people().active() + "<",
                ">" + report.people().recent() + "<", ">" + report.people().admins() + "<",
                "Plans", "Standard", "Premium", "Ultimate", format.euro(report.paidForPlans()),
                "Failed payments", "Not enough funds");
    }
}
