package app.web;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.group.model.Debts.Debt;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.group.service.GroupService;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import app.web.dto.GroupRequest;
import app.web.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Anna, Boris and Clara are in the group Vienna. Everybody has €20.00, and Dora is not in it. */
@DisplayName("Groups that share their bills")
class GroupPagesTests extends SignedInPages {

    /** The day of the exchange rates in the tests. */
    private static final String RATES_DATE = "2026-12-24";

    private static final String TODAY = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupLedger ledger;

    @Autowired
    private GroupBillService billService;

    @Autowired
    private PaymentRequestService requestService;

    @Autowired
    private CardService cardService;

    @Autowired
    private TransactionService transactionService;

    private User anna;

    private User boris;

    private User clara;

    private User dora;

    private UUID vienna;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
        clara = register("clara_m");
        dora = register("dora2026");
        vienna = groupService.create(anna, GroupRequest.builder()
                .name("Vienna").currency(Currency.getInstance("EUR")).people("boris99 clara_m").build()).getId();
        groupService.join(boris, vienna);
        groupService.join(clara, vienna);
        forget();
    }

    /* ------------------------------------------------------------- requests */

    private MockHttpServletRequestBuilder create(String name, String currency, String people) {
        return post("/groups").param("name", name).param("currency", currency).param("people", people);
    }

    private MockHttpServletRequestBuilder invite(String username) {
        return post("/groups/" + vienna + "/members").param("username", username);
    }

    private MockHttpServletRequestBuilder join() {
        return put("/groups/" + vienna + "/membership");
    }

    private MockHttpServletRequestBuilder decline() {
        return delete("/groups/" + vienna + "/invitation");
    }

    private MockHttpServletRequestBuilder leave() {
        return delete("/groups/" + vienna + "/membership");
    }

    /** A bill, for example "30 Dinner", that one of them has paid for some of them. */
    private MockHttpServletRequestBuilder bill(String amount, String description, User paidBy, User... people) {
        MockHttpServletRequestBuilder bill = post("/groups/" + vienna + "/bill").param("amount", amount)
                .param("description", description).param("paidBy", member(paidBy));
        for (User person : people) {
            bill.param("people", member(person));
        }
        return bill;
    }

    private MockHttpServletRequestBuilder remove(String description) {
        return delete("/groups/" + vienna + "/bills/" + billService.getPage(vienna, 1).bills().stream()
                .filter(bill -> description.equals(bill.description())).findFirst().orElseThrow().id());
    }

    private MockHttpServletRequestBuilder pay(User to, String amount, Wallet from) {
        return post("/groups/" + vienna + "/members/" + member(to) + "/payment").param("amount", amount)
                .param("wallet", from.getId().toString()).param("ratesDate", RATES_DATE);
    }

    private MockHttpServletRequestBuilder ask(User whom, String amount, Wallet into) {
        return post("/groups/" + vienna + "/members/" + member(whom) + "/request").param("amount", amount)
                .param("wallet", into.getId().toString());
    }

    private MockHttpServletRequestBuilder payRequest(RequestEntry request) {
        return post("/requests/" + request.id() + "/payment").param("wallet", walletOf(boris).getId().toString())
                .param("ratesDate", RATES_DATE);
    }

    private MockHttpServletRequestBuilder paidInCash(User by, String amount) {
        return post("/groups/" + vienna + "/members/" + member(by) + "/settled").param("amount", amount);
    }

    /* -------------------------------------------------------------- helpers */

    private GroupState state() {
        forget();
        return ledger.getState(vienna);
    }

    private String member(User person) {
        return state().of(person.getId()).member().toString();
    }

    /** Who still has to pay whom. */
    private List<String> debts() {
        return state().getDebts().stream().map(GroupPagesTests::describe).toList();
    }

    private static String describe(Debt<GroupPerson> debt) {
        return "%s-%s %s".formatted(debt.from().username(), debt.to().username(), debt.amount().toPlainString());
    }

    private String group(User person) throws Exception {
        return text(page("/groups/" + vienna, person));
    }

    private String groups(User person) throws Exception {
        return text(page("/groups", person));
    }

    private BigDecimal inWallet(User person) {
        return walletOf(reload(person)).getBalance();
    }

    private int statusOf(MockHttpServletRequestBuilder request, User person) throws Exception {
        return send(request, person).getResponse().getStatus();
    }

    /** What somebody reads there, on one line. */
    private static String text(String html) {
        // A balance is set in two sizes
        return html.replace("<span class=\"minor\">", "").replaceAll("(?s)<(script|style|svg).*?</\\1>", " ")
                .replaceAll("(?<=\\d)</span>(?=\\.\\d\\d)", "").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
    }

    /* ------------------------------------------------------ groups and people */

    @Test
    void whenSomebodyIsInNoGroup_thenThePageSaysWhatTheyAreFor() throws Exception {
        assertThat(groups(dora)).contains("No groups yet", "New group").doesNotContain("Vienna", "Invitations");
        assertThat(page("/transfers", dora)).contains("href=\"/groups\"");
    }

    @Test
    @DisplayName("A new group opens at once, and the others get an invitation")
    void whenAGroupIsCreated_thenTheOthersAreInvited() throws Exception {
        assertThat(text(sendAndFollow(create("Skiing", "USD", "boris99, dora2026 boris99"), anna)))
                .contains("Skiing is ready. 2 people are invited.", "You are even", "boris99 Invited",
                        "dora2026 Invited", "Nobody has added a payment yet.");

        assertThat(groups(dora)).contains("Invitations", "Skiing", "anna2026 invites you to share bills.", "Join",
                "Decline", "Everybody in it sees the payments, who takes part in them and who owes how much.");
        assertThat(groups(clara)).doesNotContain("Skiing", "Invitations");
        assertThat(groups(anna)).contains("Skiing 1 person", "Vienna 3 people");
    }

    @Test
    void whenAGroupIsCreatedWithoutOthers_thenTheyCanBeInvitedLater() throws Exception {
        assertThat(text(sendAndFollow(create("Flat", "EUR", ""), anna)))
                .contains("Flat is ready. Invite those who share bills with you.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|EUR|boris99|Give the group a name",
            "A name of more than thirty signs|EUR|boris99|Use at most 30 characters",
            "Skiing|XYZ|boris99|Choose one from the list",
            "Skiing|JPY|boris99|Choose one from the list",
            "Skiing|EUR|nobody_here|Nobody here is called nobody_here. Check the spelling.",
            "Skiing|EUR|boris99 anna2026|This is your own username. Enter somebody else&#39;s."
    })
    void whenAGroupIsNotPossible_thenTheDialogSaysWhy(String name, String currency, String people, String reason)
            throws Exception {
        assertThat(sendAndFollow(create(name, currency, people), anna)).contains(reason, "data-open-now=\"true\"");

        assertThat(groupService.getAll(anna.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Fifteen people fit into a group, whether they have joined or not")
    void whenTheGroupIsFull_thenNobodyElseIsInvited() throws Exception {
        String thirteen = IntStream.rangeClosed(1, 13).mapToObj(i -> register("guest_" + i).getUsername())
                .collect(Collectors.joining(" "));
        String tooMany = thirteen + " boris99 clara_m";

        assertThat(sendAndFollow(create("Party", "EUR", tooMany), anna))
                .contains("Fifteen people can be in one group at most.");
        assertThat(text(sendAndFollow(create("Party", "EUR", thirteen + " boris99"), anna)))
                .contains("14 people are invited.");

        UUID party = groupService.getAll(anna.getId()).stream()
                .filter(group -> group.name().equals("Party")).findFirst().orElseThrow().id();
        assertThat(sendAndFollow(post("/groups/" + party + "/members").param("username", "clara_m"), anna))
                .contains("Fifteen people can be in one group at most.");
    }

    @Test
    @DisplayName("Everybody in a group can let others in, who see nothing of it before they have joined")
    void whenSomebodyIsInvited_thenTheyCanJoin() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris, clara), anna);

        assertThat(text(sendAndFollow(invite(" dora2026 "), boris))).contains("dora2026 is invited to Vienna.");
        assertThat(groups(dora)).contains("Vienna", "boris99 invites you").doesNotContain("Dinner", "€");
        assertThat(statusOf(get("/groups/" + vienna), dora)).isEqualTo(404);

        assertThat(text(sendAndFollow(join(), dora)))
                .contains("You are in Vienna now.", "You are even", "Dinner", "anna2026 paid", "Without you");
        assertThat(state().people()).extracting(GroupPerson::username)
                .containsExactly("anna2026", "boris99", "clara_m", "dora2026");
        assertThat(text(sendAndFollow(join(), dora))).contains("You are in Vienna now.");
        assertThat(state().people()).hasSize(4);
    }

    @Test
    void whenAnInvitationIsDeclined_orWithdrawn_thenItIsNoLongerOpen() throws Exception {
        send(invite("dora2026"), anna);
        assertThat(text(sendAndFollow(decline(), dora))).contains("You declined the invitation to Vienna.")
                .doesNotContain("Invitations");
        assertThat(text(sendAndFollow(join(), dora))).contains("This invitation is no longer open.");

        send(invite("dora2026"), anna);
        assertThat(group(clara)).contains("dora2026 Invited", "Withdraw the invitation to dora2026?");
        String invited = state().invited().get(0).member().toString();
        assertThat(text(sendAndFollow(delete("/groups/" + vienna + "/members/" + invited), clara)))
                .contains("The invitation to dora2026 is withdrawn.").doesNotContain("dora2026 Invited");
        assertThat(text(sendAndFollow(join(), dora))).contains("This invitation is no longer open.");
        assertThat(state().people()).hasSize(3);
    }

    @Test
    @DisplayName("Whoever has joined is no longer a guest, so nobody gets rid of a debt or of somebody that way")
    void whenSomebodyHasJoined_thenThereIsNoInvitationToEnd() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris), anna);

        assertThat(text(sendAndFollow(decline(), boris))).contains("This invitation is no longer open.");
        assertThat(statusOf(delete("/groups/" + vienna + "/members/" + member(clara)), anna)).isEqualTo(404);

        assertThat(state().people()).extracting(GroupPerson::username).contains("boris99", "clara_m");
        assertThat(debts()).containsExactly("boris99-anna2026 15.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|Enter the username of the person you want to invite",
            "nobody_here|Nobody here is called nobody_here. Check the spelling.",
            "anna2026|This is your own username. Enter somebody else&#39;s.",
            "boris99|boris99 is already in the group.",
            "dora2026|dora2026 is already invited."
    })
    void whenSomebodyCannotBeInvited_thenTheDialogSaysWhy(String username, String reason) throws Exception {
        send(invite("dora2026"), anna);

        assertThat(sendAndFollow(invite(username), anna)).contains(reason, "data-open-now=\"true\"");

        assertThat(state().invited()).hasSize(1);
    }

    @Test
    void whenTheNameWasMistyped_thenItCanBeChanged() throws Exception {
        assertThat(text(sendAndFollow(patch("/groups/" + vienna).param("name", "Vienna 2027"), clara)))
                .contains("The group is called Vienna 2027 now.");

        assertThat(groups(boris)).contains("Vienna 2027");
        assertThat(sendAndFollow(patch("/groups/" + vienna).param("name", " "), clara))
                .contains("Give the group a name");
    }

    /* ---------------------------------------------------------------- bills */

    @Test
    @DisplayName("Whoever has paid gets the shares of the others back")
    void whenABillIsAdded_thenEverybodyOwesTheirShare() throws Exception {
        assertThat(text(sendAndFollow(bill("30", "Dinner", anna, anna, boris, clara), anna)))
                .contains("Dinner is added. Your share is €10.00.", "You get back €20.00", "boris99 pays you €10.00",
                        "clara_m pays you €10.00", "Dinner You paid, " + TODAY + " €30.00 Your share €10.00",
                        "boris99 Owes €10.00", "You Get back €20.00");

        assertThat(group(boris)).contains("You owe €10.00", "You pay anna2026 €10.00", "clara_m pays anna2026 €10.00",
                "Dinner anna2026 paid", "Your share €10.00");
        assertThat(group(clara)).containsSubsequence("Who pays whom", "You pay anna2026 €10.00", "boris99 pays anna2026 €10.00");
        assertThat(groups(boris)).contains("Vienna 3 people €10.00 You owe");
        assertThat(groups(anna)).contains("Vienna 3 people €20.00 You get back");
        assertThat(debts()).containsExactly("boris99-anna2026 10.00", "clara_m-anna2026 10.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("20.00");

        // Every form that settles something sends the amount along that it has shown
        String shown = "name=\"amount\" value=\"10.00\"";
        assertThat(page("/groups/" + vienna, boris).split(shown, -1)).hasSize(1 + 1);
        assertThat(page("/groups/" + vienna, anna).split(shown, -1)).hasSize(1 + 4);
    }

    @Test
    @DisplayName("Everybody can add what somebody else has paid, and it need not be for everybody")
    void whenOnlySomeTakePart_thenOnlyTheyOweSomething() throws Exception {
        assertThat(text(sendAndFollow(bill("12.50", "Taxi", clara, anna, boris), boris)))
                .contains("Taxi is added. Your share is €6.25.", "Taxi clara_m paid");

        assertThat(debts()).containsExactly("anna2026-clara_m 6.25", "boris99-clara_m 6.25");
        assertThat(group(clara)).contains("You get back €12.50", "Taxi You paid", "Without you", "Added by boris99");
        assertThat(text(sendAndFollow(bill("5", "Gift", clara, anna), boris))).contains("Gift is added.")
                .doesNotContain("Gift is added. Your share");
    }

    @Test
    @DisplayName("The shares add up to the amount, and whoever has paid bears the cent that is left over")
    void whenItCannotBeDividedEvenly_thenNoCentIsLost() throws Exception {
        send(bill("10", "Tickets", boris, anna, boris, clara), boris);

        assertThat(debts()).containsExactly("anna2026-boris99 3.33", "clara_m-boris99 3.33");
        assertThat(group(boris)).contains("Your share €3.34");

        send(bill("0.05", "Sweets", anna, boris, clara), anna);

        assertThat(state().people()).extracting(GroupPerson::username, GroupPerson::balance).containsExactly(
                tuple("anna2026", new BigDecimal("-3.28")), tuple("boris99", new BigDecimal("6.63")),
                tuple("clara_m", new BigDecimal("-3.35")));
    }

    @Test
    void whenTheFormOpens_thenEverybodyTakesPart_andTheSharesAreShown() throws Exception {
        String form = page("/groups/" + vienna + "/bill", anna);
        assertThat(form).containsPattern("value=\"" + member(anna) + "\"[^>]*checked")
                .containsPattern("value=\"" + member(clara) + "\"[^>]*checked")
                .containsPattern("<option value=\"" + member(anna) + "\" selected=\"selected\">You");
        assertThat(text(page("/groups/" + vienna + "/bill", clara)))
                .contains("Paid by You anna2026 boris99", "Who takes part You anna2026 boris99");

        String some = text(send(get("/groups/" + vienna + "/bill").param("amount", "10").param("description", "")
                .param("paidBy", member(anna)).param("people", member(boris), member(clara)), anna)
                .getResponse().getContentAsString());
        assertThat(some).contains("boris99 €5.00", "clara_m €5.00", "Add €10.00").doesNotContain("Say what it was for");
        assertThat(send(get("/groups/" + vienna + "/bill").param("amount", "10").param("paidBy", member(anna)), anna)
                .getResponse().getContentAsString()).doesNotContain("checked=", "Add €10.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''|Dinner|3|Enter an amount",
            "0|Dinner|3|Enter an amount above zero",
            "ten|Dinner|3|Enter an amount",
            "0.02|Dinner|3|This is too little to split it between 3 people",
            "30|''|3|Say what it was for",
            "30|Dinner|0|Choose who takes part"
    })
    void whenABillIsNotPossible_thenTheFormSaysWhy(String amount, String description, int people, String reason)
            throws Exception {
        User[] some = Arrays.copyOf(new User[]{anna, boris, clara}, people);

        MockHttpServletRequestBuilder bill = bill(amount, description, anna, some);

        assertThat(send(bill, anna).getResponse().getContentAsString()).contains(reason);
        assertThat(state().getDebts()).isEmpty();
    }

    @Test
    @DisplayName("Nobody owes something in a group that they have not joined")
    void whenSomebodyIsOnlyInvited_thenTheyDoNotTakePart() throws Exception {
        send(invite("dora2026"), anna);
        String invited = state().invited().get(0).member().toString();
        assertThat(page("/groups/" + vienna + "/bill", anna)).doesNotContain("dora2026");

        for (MockHttpServletRequestBuilder bill : List.of(bill("30", "Dinner", anna, anna).param("people", invited),
                bill("30", "Dinner", anna, anna).param("people", UUID.randomUUID().toString()))) {
            assertThat(send(bill, anna).getResponse().getContentAsString()).contains("Choose who takes part");
        }
        MockHttpServletRequestBuilder paidByHer = post("/groups/" + vienna + "/bill").param("amount", "30")
                .param("description", "Dinner").param("paidBy", invited).param("people", member(anna));
        assertThat(send(paidByHer, anna).getResponse().getContentAsString()).contains("Choose who has paid");

        assertThat(state().getDebts()).isEmpty();
    }

    @Test
    @DisplayName("Whoever has added or paid a bill can remove it, nobody else")
    void whenABillWasAMistake_thenItCanBeRemoved() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris, clara), boris);
        assertThat(group(clara)).doesNotContain("Remove Dinner");
        assertThat(text(sendAndFollow(remove("Dinner"), clara)))
                .contains("Only those who have added or paid it can remove it.");
        assertThat(debts()).hasSize(2);

        assertThat(group(anna)).contains("Remove Dinner");
        assertThat(text(sendAndFollow(remove("Dinner"), boris))).contains("Dinner is removed.")
                .doesNotContain("anna2026 paid");
        assertThat(state().getDebts()).isEmpty();

        send(bill("30", "Lunch", anna, anna, boris, clara), boris);
        assertThat(text(sendAndFollow(remove("Lunch"), anna))).contains("Lunch is removed.");
    }

    @Test
    @DisplayName("There are many bills after a long journey, so they come in pages")
    void whenThereAreManyBills_thenThePageShowsTheLatestOnes() throws Exception {
        for (int i = 1; i <= 21; i++) {
            send(bill("3", "Bill " + i, anna, anna, boris, clara), anna);
        }

        assertThat(group(anna)).contains("Bill 21 You paid", "Bill 2 You paid", "Page 1 of 2", "Older")
                .doesNotContain("Bill 1 You paid", "Newer");
        assertThat(text(page("/groups/" + vienna + "?page=2", anna))).contains("Bill 1 You paid", "Page 2 of 2", "Newer")
                .doesNotContain("Bill 21", "Older");
        assertThat(text(page("/groups/" + vienna + "?page=99", anna))).contains("Page 2 of 2");
        assertThat(text(page("/groups/" + vienna + "?page=x", anna))).contains("Page 1 of 2");
        assertThat(debts()).containsExactly("boris99-anna2026 21.00", "clara_m-anna2026 21.00");
    }

    /* ---------------------------------------------------- from the activity */

    /** A card payment of one of them. */
    private Transaction buy(User person, String amount) {
        Card card = cardService.getAll(person.getId()).stream().findFirst()
                .orElseGet(() -> cardService.create(person, CardRequest.builder().name("Everyday")
                        .wallet(walletOf(person).getId()).colour(CardColour.IRIS).build()));
        Transaction payment = cardService.pay(person, card.getId(), Shop.NOODLE_HOUSE, new BigDecimal(amount));
        forget();
        return payment;
    }

    private MockHttpServletRequestBuilder share(Transaction payment, User... people) {
        return bill("12.00", "Noodle House", anna, people).param("payment", payment.getId().toString());
    }

    @Test
    @DisplayName("A card payment is in the form already, and it leads from the activity to the group and back")
    void whenACardHasPaid_thenThePaymentCanBeAddedWithoutTypingAnything() throws Exception {
        LocalDateTime saturday = LocalDateTime.of(2026, 12, 19, 20, 15);
        Transaction dinner = buy(anna, "12.00");
        entityManager.createQuery("update Transaction payment set payment.createdOn = :saturday where payment = :dinner")
                .setParameter("saturday", saturday).setParameter("dinner", dinner).executeUpdate();
        String address = "/groups/" + vienna + "/bill?payment=" + dinner.getId();
        assertThat(page("/transactions/" + dinner.getId(), anna)).contains("href=\"" + address + "\"")
                .contains("Add to Vienna").doesNotContain("<dt>Group</dt>");
        assertThat(page("/groups/" + vienna + "/bill", anna)).contains("Add a card payment", address);

        String form = page(address, anna);
        assertThat(form).contains("value=\"12.00\"", "value=\"Noodle House\"", "Add €12.00",
                "name=\"payment\" value=\"" + dinner.getId() + "\"").doesNotContain("<select");
        assertThat(text(form)).contains("You €4.00", "boris99 €4.00", "clara_m €4.00");

        assertThat(text(sendAndFollow(share(dinner, anna, boris, clara), anna)))
                .contains("Noodle House is added. Your share is €4.00.", "See it in your activity");
        assertThat(debts()).containsExactly("boris99-anna2026 4.00", "clara_m-anna2026 4.00");
        assertThat(billService.getPage(vienna, 1).bills().get(0).paidOn()).isEqualTo(saturday);
        assertThat(page("/transactions/" + dinner.getId(), anna))
                .containsPattern("<dt>Group</dt><dd><a href=\"/groups/" + vienna + "\">Vienna</a>")
                .doesNotContain("Add to Vienna", "Add to a group");
        assertThat(page("/groups/" + vienna + "/bill", anna)).doesNotContain("Add a card payment");
        assertThat(group(boris)).contains("Noodle House anna2026 paid").doesNotContain("See it in your activity");
    }

    @Test
    void whenAPaymentIsInTheGroupAlready_thenItIsNotAddedTwice() throws Exception {
        Transaction dinner = buy(anna, "12.00");
        send(share(dinner, anna, boris), anna);

        assertThat(send(share(dinner, anna, boris), anna).getResponse().getContentAsString())
                .contains("This payment is already in Vienna");

        assertThat(debts()).containsExactly("boris99-anna2026 6.00");
    }

    @Test
    @DisplayName("What somebody has paid with a card was paid by them, and only they can add it")
    void whenThePaymentIsOfSomebodyElse_orNoCardPayment_thenItIsNotAdded() throws Exception {
        Transaction dinner = buy(anna, "12.00");
        assertThat(statusOf(share(dinner, anna, boris), boris)).isEqualTo(404);
        assertThat(statusOf(get("/groups/" + vienna + "/bill").param("payment", dinner.getId().toString()), boris))
                .isEqualTo(404);
        Transaction gift = walletService.transfer(anna, TransferRequest.builder().walletId(walletOf(anna).getId())
                .recipientUsername("dora2026").amount(new BigDecimal("2")).build());
        Transaction declined = buy(anna, "99.00");
        for (Transaction payment : List.of(gift, declined)) {
            assertThat(send(share(payment, anna, boris), anna).getResponse().getContentAsString())
                    .contains("Only what was paid with a card can be added from the activity");
            assertThat(page("/transactions/" + payment.getId(), anna)).doesNotContain("Add to Vienna");
        }
        assertThat(state().getDebts()).isEmpty();

        // Whatever else the browser says about who has paid
        send(bill("12.00", "Noodle House", boris, anna, boris).param("payment", dinner.getId().toString()), anna);
        assertThat(debts()).containsExactly("boris99-anna2026 6.00");
    }

    @Test
    @DisplayName("Whoever is in several groups chooses one, and whoever is in none sees nothing of them")
    void whenThereAreSeveralGroups_thenTheTransactionAsksWhich() throws Exception {
        UUID flat = groupService.create(anna, GroupRequest.builder().name("Flat")
                .currency(Currency.getInstance("USD")).build()).getId();
        Transaction dinner = buy(anna, "12.00");

        assertThat(page("/transactions/" + dinner.getId(), anna)).contains("Add to a group", "Which group?",
                "/groups/" + vienna + "/bill?payment=" + dinner.getId(),
                "/groups/" + flat + "/bill?payment=" + dinner.getId());
        // €12.00 at 1 EUR = 1.0695 USD
        assertThat(page("/groups/" + flat + "/bill?payment=" + dinner.getId(), anna)).contains("value=\"12.83\"");

        assertThat(page("/transactions/" + buy(dora, "3.00").getId(), dora)).doesNotContain("Add to", "Which group?");
    }

    @Test
    @DisplayName("The payment that has settled a debt says for which group it was, to both of them")
    void whenADebtWasPaid_thenThePaymentLeadsToTheGroup() throws Exception {
        send(bill("20", "Dinner", anna, anna, boris), anna);

        assertThat(sendAndFollow(pay(anna, "10.00", walletOf(boris)), boris))
                .containsPattern("<dt>Group</dt><dd><a href=\"/groups/" + vienna + "\">Vienna</a>");
        assertThat(group(boris)).contains("See it in your activity");
        assertThat(group(anna)).doesNotContain("See it in your activity");

        send(paidInCash(clara, "0.00"), anna);
        send(leave(), boris);
        String payment = "/transactions/" + transactionService.getAllByUserId(boris.getId()).stream()
                .filter(found -> found.getType() == TransactionType.WITHDRAWAL).findFirst().orElseThrow().getId();
        assertThat(page(payment, boris)).contains("Sent to anna2026").doesNotContain("<dt>Group</dt>");
    }

    /* ------------------------------------------------------------- settling up */

    @Test
    @DisplayName("Whoever owes as much as they get is left out, so there are as few payments as possible")
    void whenDebtsGoRound_thenTheShortestWayIsShown() throws Exception {
        send(bill("10", "Taxi", anna, boris), anna);
        send(bill("10", "Lunch", boris, clara), boris);

        assertThat(debts()).containsExactly("clara_m-anna2026 10.00");
        assertThat(group(boris)).contains("You are even", "clara_m pays anna2026 €10.00",
                "Worked out so that there are as few payments as possible.");
    }

    @Test
    @DisplayName("A debt is paid straight from the group, and it is even afterwards")
    void whenTheDebtIsPaid_thenTheMoneyArrives() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        assertThat(group(boris)).contains("Pay anna2026", "Pay €5.00");

        String payment = text(sendAndFollow(pay(anna, "5.00", walletOf(boris)), boris));

        assertThat(payment).contains("Sent to anna2026", "-€5.00", "Vienna");
        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("25.00");
        assertThat(debts()).containsExactly("clara_m-anna2026 5.00");
        assertThat(group(boris)).contains("You are even", "You paid anna2026", "Settled").doesNotContain("Pay €5.00");
        assertThat(group(clara)).contains("boris99 paid anna2026 Settled");
    }

    @Test
    @DisplayName("Nobody pays another amount than the one on the page")
    void whenTheAmountsHaveChanged_thenNothingIsPaid() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        MockHttpServletRequestBuilder old = pay(anna, "5.00", walletOf(boris));
        send(bill("3", "Coffee", anna, boris), anna);

        assertThat(text(sendAndFollow(old, boris)))
                .contains("The amounts in Vienna have changed. Look at them again.", "You owe €8.00");
        assertThat(text(sendAndFollow(pay(clara, "5.00", walletOf(boris)), boris))).contains("have changed");
        assertThat(text(sendAndFollow(pay(boris, "8.00", walletOf(anna)), anna))).contains("have changed");
        assertThat(text(sendAndFollow(pay(boris, "8.00", walletOf(boris)), boris))).contains("have changed");

        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(debts()).containsExactly("boris99-anna2026 8.00", "clara_m-anna2026 5.00");
    }

    @Test
    void whenThereIsTooLittleInTheWallet_thenTheDialogSaysSo() throws Exception {
        send(bill("90", "Hotel", anna, anna, boris, clara), anna);

        assertThat(sendAndFollow(pay(anna, "30.00", walletOf(boris)), boris))
                .contains("There is not that much in Vault Zero", "data-open-now=\"true\"");
        assertThat(sendAndFollow(post("/groups/" + vienna + "/members/" + member(anna) + "/payment")
                .param("amount", "30.00"), boris)).contains("Choose a wallet");
        assertThat(statusOf(pay(anna, "30.00", walletOf(clara)), boris)).isEqualTo(404);

        assertThat(debts()).hasSize(2);
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("From a wallet in another currency it takes what the page says")
    void whenTheWalletHasAnotherCurrency_thenTheAmountIsConverted() throws Exception {
        boris = switchTo(SubscriptionType.PREMIUM, boris);
        Wallet dollars = walletService.open(boris, "New York", Currency.getInstance("USD"));
        walletService.topUp(boris, dollars.getId(), new BigDecimal("50"));
        send(bill("30", "Dinner", anna, anna, boris, clara), anna);
        assertThat(group(boris)).contains("New York, $50.00, you pay $10.70");

        assertThat(sendAndFollow(post("/groups/" + vienna + "/members/" + member(anna) + "/payment")
                .param("amount", "10.00").param("wallet", dollars.getId().toString())
                .param("ratesDate", "2026-12-23"), boris)).contains("The exchange rate has changed.");
        assertThat(inWallet(anna)).isEqualByComparingTo("20.00");

        send(pay(anna, "10.00", dollars), boris);

        assertThat(inWallet(anna)).isEqualByComparingTo("30.00");
        assertThat(walletService.getOwn(reload(boris), dollars.getId()).getBalance()).isEqualByComparingTo("39.30");
        assertThat(debts()).containsExactly("clara_m-anna2026 10.00");

        assertThat(sendAndFollow(post("/groups/" + vienna + "/members/" + member(anna) + "/payment")
                .param("amount", "10.00").param("wallet", walletOf(clara).getId().toString())
                .param("ratesDate", "2026-12-23"), clara)).doesNotContain("The exchange rate has changed.");
    }

    @Test
    @DisplayName("A group in dollars is settled in dollars, also between wallets in euros")
    void whenTheGroupHasAnotherCurrency_thenTheAmountIsConvertedTwice() throws Exception {
        useGroupInDollars();
        send(bill("20", "Cab", anna, anna, boris), anna);
        assertThat(group(boris)).contains("You pay anna2026 $10.00", "Vault Zero, €20.00, you pay €9.35");

        assertThat(sendAndFollow(post("/groups/" + vienna + "/members/" + member(anna) + "/payment")
                .param("amount", "10.00").param("wallet", walletOf(boris).getId().toString())
                .param("ratesDate", "2026-12-23"), boris)).contains("The exchange rate has changed.");
        send(pay(anna, "10.00", walletOf(boris)), boris);

        assertThat(inWallet(boris)).isEqualByComparingTo("10.65");
        assertThat(inWallet(anna)).isEqualByComparingTo("29.35");
        assertThat(state().getDebts()).isEmpty();
    }

    /** For anna and boris, whose wallets are in euros. */
    private void useGroupInDollars() {
        vienna = groupService.create(anna, GroupRequest.builder().name("New York")
                .currency(Currency.getInstance("USD")).people("boris99").build()).getId();
        groupService.join(boris, vienna);
    }

    @Test
    @DisplayName("Who asks for dollars may want them in euros. The group still counts in dollars")
    void whenTheRequestHasAnotherCurrency_thenItSettlesWhatTheGroupHasSaid() throws Exception {
        useGroupInDollars();
        send(bill("20", "Cab", anna, anna, boris), anna);

        send(ask(boris, "10.00", walletOf(anna)).param("ratesDate", RATES_DATE), anna);
        UUID request = requestService.getOpen(boris.getId()).get(0).id();
        send(post("/requests/" + request + "/payment").param("wallet", walletOf(boris).getId().toString())
                .param("ratesDate", RATES_DATE), boris);

        assertThat(inWallet(anna)).isEqualByComparingTo("29.35");
        assertThat(state().getDebts()).isEmpty();
    }

    @Test
    void whenNothingWouldArrive_thenTheDebtStays() throws Exception {
        useGroupInDollars();
        send(bill("0.02", "Sweet", anna, anna, boris), anna);

        assertThat(text(sendAndFollow(pay(anna, "0.01", walletOf(boris)), boris)))
                .contains("This is too little to convert it to EUR.");
        assertThat(debts()).containsExactly("boris99-anna2026 0.01");
    }

    @Test
    @DisplayName("Settling up with a request works like any other, and the group knows when it is paid")
    void whenSomebodyIsAsked_andPays_thenTheyAreEven() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);

        assertThat(text(sendAndFollow(ask(boris, "5.00", walletOf(anna)), anna)))
                .contains("You requested €5.00 from boris99.", "boris99 pays you Asked on " + TODAY + " €5.00");
        assertThat(group(boris)).contains("You pay anna2026 Asked on " + TODAY + " €5.00");
        assertThat(text(page("/requests", boris))).contains("anna2026", "“Vienna”", "€5.00");

        RequestEntry request = requestService.getOpen(boris.getId()).get(0);
        send(payRequest(request), boris);

        assertThat(inWallet(anna)).isEqualByComparingTo("25.00");
        assertThat(debts()).containsExactly("clara_m-anna2026 5.00");
        assertThat(group(clara)).contains("boris99 paid anna2026 Settled");
        assertThat(sendAndFollow(payRequest(request), boris)).contains("This request has already been paid.");
    }

    @Test
    void whenARequestIsDeclined_orCancelled_thenTheDebtIsStillThere() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);
        send(patch("/requests/" + requestService.getOpen(boris.getId()).get(0).id() + "/declined"), boris);
        assertThat(debts()).hasSize(2);
        assertThat(group(anna)).doesNotContain("Asked on");

        send(ask(boris, "5.00", walletOf(anna)), anna);
        send(patch("/requests/" + requestService.getOpen(boris.getId()).get(0).id() + "/cancelled"), anna);
        assertThat(debts()).hasSize(2);
    }

    @Test
    @DisplayName("Nobody is asked twice for the same. If the amount has changed, the new request replaces the old one")
    void whenSomebodyIsAskedAgain_thenThereIsOnlyOneRequest() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);

        assertThat(sendAndFollow(ask(boris, "5.00", walletOf(anna)), anna))
                .contains("You have already asked boris99 for this.");
        send(bill("3", "Coffee", anna, boris), anna);
        assertThat(sendAndFollow(ask(boris, "5.00", walletOf(anna)), anna)).contains("have changed");
        assertThat(requestService.getOpen(boris.getId())).extracting(RequestEntry::amount)
                .containsExactly(new BigDecimal("5.00"));

        send(ask(boris, "8.00", walletOf(anna)), anna);
        assertThat(requestService.getOpen(boris.getId())).extracting(RequestEntry::amount)
                .containsExactly(new BigDecimal("8.00"));
        assertThat(sendAndFollow(ask(anna, "5.00", walletOf(boris)), boris)).contains("have changed");
    }

    @Test
    @DisplayName("If the debt is paid in the group, the request for it has been answered as well")
    void whenTheDebtIsPaidDirectly_thenTheRequestEnds() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);

        send(pay(anna, "5.00", walletOf(boris)), boris);

        assertThat(requestService.getOpen(boris.getId())).isEmpty();
        assertThat(requestService.getAnswered(boris.getId())).extracting(RequestEntry::getOutcome)
                .containsExactly("You paid");
        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
        assertThat(debts()).containsExactly("clara_m-anna2026 5.00");
    }

    @Test
    @DisplayName("If more has come up since then, everything is paid at once and the old request is taken back")
    void whenMoreIsPaidThanWasAskedFor_thenTheRequestEnds() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);
        send(bill("3", "Coffee", anna, boris), anna);

        send(pay(anna, "8.00", walletOf(boris)), boris);

        assertThat(requestService.getAnswered(boris.getId())).extracting(RequestEntry::getOutcome)
                .containsExactly("Taken back");
        assertThat(inWallet(boris)).isEqualByComparingTo("12.00");
        assertThat(debts()).containsExactly("clara_m-anna2026 5.00");
    }

    @Test
    @DisplayName("Nobody pays a request for more than they still owe, for example because the bill was deleted")
    void whenLessIsOwedThanWasAskedFor_thenTheRequestCannotBePaid() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);
        send(remove("Dinner"), anna);
        MockHttpServletRequestBuilder payment = payRequest(requestService.getOpen(boris.getId()).get(0));
        assertThat(sendAndFollow(payment, boris)).contains("The amounts in Vienna have changed. Look at them again.");

        send(bill("4.99", "Coffee", anna, boris), anna);
        assertThat(sendAndFollow(payment, boris)).contains("The amounts in Vienna have changed. Look at them again.");

        assertThat(debts()).containsExactly("boris99-anna2026 4.99");
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(requestService.getOpen(boris.getId())).hasSize(1);
        assertThat(statusOf(payment, clara)).isEqualTo(404);
    }

    @Test
    @DisplayName("If more has come up since then, a request can still be paid, and the rest is left")
    void whenMoreIsOwedThanWasAskedFor_thenTheRequestCanBePaid() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);
        send(bill("3", "Coffee", anna, boris), anna);

        send(payRequest(requestService.getOpen(boris.getId()).get(0)), boris);

        assertThat(inWallet(boris)).isEqualByComparingTo("15.00");
        assertThat(debts()).containsExactlyInAnyOrder("clara_m-anna2026 5.00", "boris99-anna2026 3.00");
    }

    @Test
    @DisplayName("What was paid in cash is marked as paid by whoever has got it, and no money moves")
    void whenSomebodyHasPaidInCash_thenTheyAreEven() throws Exception {
        send(bill("15", "Dinner", anna, anna, boris, clara), anna);
        send(ask(boris, "5.00", walletOf(anna)), anna);

        assertThat(text(sendAndFollow(paidInCash(boris, "5.00"), anna)))
                .contains("€5.00 from boris99 is marked as paid.", "boris99 paid you Marked as paid");

        assertThat(debts()).containsExactly("clara_m-anna2026 5.00");
        assertThat(requestService.getOpen(boris.getId())).isEmpty();
        assertThat(inWallet(boris)).isEqualByComparingTo("20.00");
        assertThat(inWallet(anna)).isEqualByComparingTo("20.00");
        assertThat(text(sendAndFollow(paidInCash(anna, "5.00"), clara))).contains("have changed");
        assertThat(text(sendAndFollow(paidInCash(clara, "4.00"), anna))).contains("have changed");
        assertThat(debts()).hasSize(1);
    }

    /* -------------------------------------------------------------- leaving */

    @Test
    @DisplayName("Nobody leaves a group while they owe something there or get something back")
    void whenSomethingIsNotSettled_thenNobodyLeaves() throws Exception {
        send(bill("20", "Dinner", anna, anna, boris), anna);
        assertThat(group(boris)).contains("You still owe €10.00. Settle it first, then you can leave.");
        assertThat(group(anna)).contains("You still get €10.00 back. When it is settled, you can leave.");

        for (User person : List.of(anna, boris)) {
            assertThat(text(sendAndFollow(leave(), person)))
                    .contains("You can leave Vienna when you are even with the others.");
        }

        assertThat(state().people()).hasSize(3);
    }

    @Test
    @DisplayName("Whoever is even can leave. Their part in the bills stays, so the sums still add up")
    void whenSomebodyIsEven_thenTheyCanLeave() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris, clara), anna);
        send(pay(anna, "10.00", walletOf(boris)), boris);

        assertThat(text(sendAndFollow(leave(), boris))).contains("You have left Vienna.").doesNotContain("3 people");

        assertThat(statusOf(get("/groups/" + vienna), boris)).isEqualTo(404);
        assertThat(group(anna)).contains("boris99 paid you", "clara_m pays you €10.00").doesNotContain("boris99 Is even");
        assertThat(debts()).containsExactly("clara_m-anna2026 10.00");
        // Removing it would leave somebody with money who is not there any more
        assertThat(group(anna)).doesNotContain("Remove Dinner");
        assertThat(text(sendAndFollow(delete("/groups/" + vienna + "/bills/" + billService.getPage(vienna, 1).bills()
                .get(1).id()), anna))).contains("boris99 is no longer in the group, so this stays as it is.");
        assertThat(debts()).hasSize(1);

        send(invite("boris99"), anna);
        send(join(), boris);
        assertThat(group(boris)).contains("You are even", "Dinner");
    }

    @Test
    @DisplayName("What was paid through the application stays, because the money has really moved")
    void whenADebtWasPaid_thenThatCannotBeRemoved() throws Exception {
        send(bill("20", "Dinner", anna, anna, boris), anna);
        send(pay(anna, "10.00", walletOf(boris)), boris);
        UUID paid = billService.getPage(vienna, 1).bills().get(0).id();

        assertThat(group(boris)).doesNotContain("Remove this payment");
        assertThat(text(sendAndFollow(delete("/groups/" + vienna + "/bills/" + paid), boris)))
                .contains("This was paid through the app, so it stays.");
        assertThat(state().getDebts()).isEmpty();

        send(bill("8", "Lunch", boris, clara), boris);
        send(paidInCash(clara, "8.00"), boris);
        UUID cash = billService.getPage(vienna, 1).bills().get(0).id();
        assertThat(group(clara)).contains("You paid boris99 Marked as paid").doesNotContain("Remove this payment");
        assertThat(text(sendAndFollow(delete("/groups/" + vienna + "/bills/" + cash), clara)))
                .contains("Only boris99 can take that back.");
        assertThat(group(boris)).contains("Remove this payment");
        assertThat(text(sendAndFollow(delete("/groups/" + vienna + "/bills/" + cash), boris)))
                .contains("This is no longer marked as paid.");
        assertThat(debts()).containsExactly("clara_m-boris99 8.00");
    }

    @Test
    @DisplayName("Requests that are still open end when one of the two leaves")
    void whenSomebodyLeaves_thenTheirRequestsEnd() throws Exception {
        send(bill("10", "Taxi", anna, boris), anna);
        send(ask(boris, "10.00", walletOf(anna)), anna);
        send(bill("10", "Lunch", boris, anna), boris);
        assertThat(state().getDebts()).isEmpty();

        send(leave(), boris);

        assertThat(requestService.getOpen(anna.getId())).isEmpty();
    }

    @Test
    @DisplayName("The last one takes the group with them, and with it the invitations that are still open")
    void whenTheLastOneLeaves_thenTheGroupIsGone() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris, clara), anna);
        send(paidInCash(boris, "10.00"), anna);
        send(paidInCash(clara, "10.00"), anna);
        send(leave(), boris);
        send(leave(), clara);
        send(invite("dora2026"), anna);
        assertThat(group(anna)).contains("You are the only one in it, so it is deleted with all its payments.");

        assertThat(text(sendAndFollow(leave(), anna))).contains("You have left Vienna.", "No groups yet");

        assertThat(groups(dora)).doesNotContain("Vienna");
        assertThat(text(sendAndFollow(join(), dora))).contains("This invitation is no longer open.");
        assertThat(entityManager.createQuery("select count(bill) from GroupBill bill", Long.class).getSingleResult())
                .isZero();
    }

    /* ------------------------------------------------------ who may do what */

    @Test
    @DisplayName("Whoever is not in the group finds nothing there")
    void whenSomebodyIsNotInIt_thenThereIsNoSuchGroup() throws Exception {
        send(bill("30", "Dinner", anna, anna, boris, clara), anna);
        MockHttpServletRequestBuilder rename = patch("/groups/" + vienna).param("name", "Mine");

        for (MockHttpServletRequestBuilder request : List.of(get("/groups/" + vienna), rename,
                get("/groups/" + vienna + "/bill"), bill("5", "Snack", anna, anna), remove("Dinner"), leave(),
                invite("dora2026"), delete("/groups/" + vienna + "/members/" + member(anna)),
                pay(anna, "10.00", walletOf(dora)), ask(boris, "10.00", walletOf(dora)), paidInCash(boris, "10.00"),
                get("/groups/" + UUID.randomUUID()))) {
            assertThat(statusOf(request, dora)).isEqualTo(404);
        }

        assertThat(debts()).hasSize(2);
        assertThat(state().people()).hasSize(3);
    }

    @Test
    void whenTheTextsHaveMarkup_thenTheOthersSeeThemAsTheyAre() throws Exception {
        send(patch("/groups/" + vienna).param("name", "<b>Trip</b>"), anna);
        send(bill("9", "<script>alert(1)</script>", anna, anna, boris, clara), anna);

        assertThat(page("/groups/" + vienna, boris)).contains("&lt;b&gt;Trip&lt;/b&gt;", "&lt;script&gt;alert(1)")
                .doesNotContain("<b>Trip", "<script>alert");
        assertThat(page("/groups", boris)).contains("&lt;b&gt;Trip&lt;/b&gt;").doesNotContain("<b>Trip");
    }
}
