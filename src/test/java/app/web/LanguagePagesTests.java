package app.web;

import app.language.Language;
import app.subscription.model.SubscriptionType;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.user.repository.UserRepository;
import app.web.dto.EditProfileRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** In which language somebody gets a page: the one they have chosen, or else the one that their browser asks for. */
class LanguagePagesTests extends SignedInPages {

    private static final String GERMAN_BROWSER = "de-AT,de;q=0.9,en;q=0.8";

    /** Somebody in the form for a new payment in a group. */
    private static final Pattern PERSON = Pattern.compile("<input type=\"checkbox\"[^>]* value=\"([^\"]+)\"");

    @MockitoSpyBean
    private UserRepository userRepository;

    @Autowired
    private TransactionService transactionService;

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        anna = register("anna2026");
        boris = register("boris99");
    }

    /** @param asked what the browser prefers, or null if it does not say */
    private String open(MockHttpServletRequestBuilder request, String asked, User account) throws Exception {
        if (asked != null) {
            request.header(HttpHeaders.ACCEPT_LANGUAGE, asked);
        }
        if (account != null) {
            request.with(user(as(account, UserRole.USER)));
        }
        return mockMvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder transfer(String amount, String recipient) {
        return post("/transfers").with(csrf()).param("amount", amount).param("recipientUsername", recipient)
                .param("walletId", walletOf(anna).getId().toString());
    }

    private void choose(User account, Language language) {
        account.setLanguage(language);
        userRepository.saveAndFlush(account);
        forget();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "de-AT,de;q=0.9,en;q=0.8 | de | Passwort",
            "bg                      | bg | Парола",
            "en-GB,de;q=0.5          | en | Password",
            "fr,de;q=0.7,en;q=0.3    | de | Passwort",
            "fr-CA,ja                | en | Password",
            "none                    | en | Password"})
    @DisplayName("Whoever is not signed in reads what their browser asks for, and English if that is none of ours")
    void whenNobodyIsSignedIn_thenTheBrowserDecides(String asked, String language, String password) throws Exception {
        String html = open(get("/login"), asked, null);

        assertThat(html).contains("<html lang=\"" + language + "\"").contains(">" + password + "</label>");
    }

    @Test
    @DisplayName("What somebody has chosen counts more than what the browser asks for, wherever they log in")
    void whenALanguageIsChosen_thenItCountsMoreThanTheBrowser() throws Exception {
        assertThat(open(get("/home"), GERMAN_BROWSER, anna)).contains("<html lang=\"de\"");

        choose(anna, Language.BULGARIAN);

        assertThat(open(get("/home"), GERMAN_BROWSER, anna)).contains("<html lang=\"bg\"");
        assertThat(open(get("/home"), null, anna)).contains("<html lang=\"bg\"");
        assertThat(open(get("/home"), GERMAN_BROWSER, boris)).contains("<html lang=\"de\"");

        choose(anna, Language.ENGLISH);

        assertThat(open(get("/home"), GERMAN_BROWSER, anna)).contains("<html lang=\"en\"");
    }

    @Test
    @DisplayName("It is chosen in the profile, where every language has the name it gives itself")
    void whenALanguageIsChosenInTheProfile_thenThePagesAreInIt() throws Exception {
        String profile = "/users/" + anna.getId() + "/profile";

        assertThat(open(get(profile), null, anna)).contains("<option value=\"\">The one of your browser</option>")
                .contains("<option value=\"ENGLISH\" lang=\"en\">English</option>")
                .contains("<option value=\"GERMAN\" lang=\"de\">Deutsch</option>")
                .contains("<option value=\"BULGARIAN\" lang=\"bg\">Български</option>");

        send(put(profile).param("language", "GERMAN"), anna);

        assertThat(open(get("/home"), "bg", anna)).contains("<html lang=\"de\"");
        assertThat(open(get(profile), "bg", anna))
                .contains("<option value=\"GERMAN\" lang=\"de\" selected=\"selected\">Deutsch</option>");

        send(put(profile).param("language", ""), anna);

        assertThat(userService.getById(anna.getId()).getLanguage()).isNull();
        assertThat(open(get("/home"), "bg", anna)).contains("<html lang=\"bg\"");
    }

    @Test
    void whenTheProfileAsksForALanguageThatIsNotThere_thenItSaysSo_andNothingIsSaved() throws Exception {
        String html = open(put("/users/" + anna.getId() + "/profile").with(csrf())
                .param("language", "KLINGON"), GERMAN_BROWSER, anna);

        assertThat(html).contains("Wähle eine aus der Liste").doesNotContain("Choose one");
        assertThat(userService.getById(anna.getId()).getLanguage()).isNull();
    }

    @Test
    @DisplayName("What is wrong with a form is told in the same language: by its rules, by its type and by the application")
    void whenAFormIsTurnedDown_thenTheReasonIsInTheSameLanguage() throws Exception {
        choose(anna, Language.GERMAN);

        String empty = open(transfer("", ""), null, anna);
        String letters = open(transfer("much", "boris99"), null, anna);
        String unknown = open(transfer("5", "nobody_1"), null, anna);

        assertThat(empty).contains("Gib einen Betrag ein");
        assertThat(letters).contains("Gib einen Betrag wie 12,50 ein");
        assertThat(unknown).contains("Hier heißt niemand nobody_1.");
    }

    @Test
    @DisplayName("So is what is wrong with a form in a dialog, and what is wrong with a button")
    void whenADialogIsTurnedDown_thenTheReasonIsInTheSameLanguage() throws Exception {
        choose(anna, Language.GERMAN);
        String wallet = walletOf(anna).getId().toString();

        String field = sendAndFollow(post("/requests").param("amount", "5").param("username", "nobody_1")
                .param("wallet", wallet), anna);
        String button = sendAndFollow(delete("/groups/" + UUID.randomUUID() + "/invitation"), anna);

        assertThat(field).contains("Hier heißt niemand nobody_1.").doesNotContain("Nobody here");
        assertThat(button).contains("Diese Einladung ist nicht mehr offen.");
    }

    @Test
    @DisplayName("Every page that shows a form again does it, too")
    void whenAPageShowsAFormAgain_thenTheReasonIsInTheSameLanguage() throws Exception {
        String address = "boris@example.com";
        userService.updateProfile(EditProfileRequest.builder().email(address).build(), boris.getId());
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        String from = walletOf(anna).getId().toString();
        String to = walletService.open(anna, "Dollars", Currency.getInstance("USD")).getId().toString();
        choose(reload(anna), Language.GERMAN);
        String group = send(post("/groups").param("name", "Flat").param("currency", "EUR")
                .param("people", "boris99"), anna).getResponse().getRedirectedUrl();
        send(put(group + "/membership"), boris);
        String[] both = PERSON.matcher(page(group + "/bill", anna)).results()
                .map(person -> person.group(1)).toArray(String[]::new);

        Map<MockHttpServletRequestBuilder, String> reasons = Map.of(
                post("/exchange").param("from", from).param("to", to).param("amount", "500"),
                "So viel ist nicht in Vault Zero",
                post(group + "/bill").param("amount", "0.01").param("description", "Tea")
                        .param("paidBy", both[0]).param("people", both),
                "Das ist zu wenig, um es auf 2 Personen aufzuteilen",
                post("/requests/split").param("amount", "5").param("wallet", from).param("people", "nobody_1"),
                "Hier heißt niemand nobody_1.",
                post("/subscriptions").param("subscriptionType", "PREMIUM").param("period", "MONTHLY")
                        .param("walletId", from), "Du hast den Premium-Tarif schon.",
                post("/register").param("username", "boris99").param("password", "river-77-blue")
                        .param("country", "GERMANY"), "Dieser Benutzername ist schon vergeben.",
                put("/users/" + anna.getId() + "/profile").param("email", address),
                "Diese E-Mail-Adresse gehört schon zu einem anderen Konto.");

        for (Map.Entry<MockHttpServletRequestBuilder, String> form : reasons.entrySet()) {
            assertThat(open(form.getKey().with(csrf()), null, anna)).contains(form.getValue());
        }
    }

    @Test
    @DisplayName("The search finds a payment by the words it has on the page: its kind, its plan and its category")
    void whenSomebodySearches_thenTheWordsOfTheirLanguageAreFound() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        choose(anna, Language.GERMAN);
        String payment = "/transactions/" + transactionService.getLatestByUserId(anna.getId(), 1).get(0).getId();
        send(put(payment + "/category").param("category", "TRAVEL"), anna);

        for (String words : List.of("Zahlung für den Tarif", "premium-tarif", "Reisen")) {
            assertThat(page("/transactions?q=" + words, anna)).as(words).contains(payment);
        }
        for (String words : List.of("Plan payment", "Premium plan", "Travel")) {
            assertThat(page("/transactions?q=" + words, anna)).as(words).doesNotContain(payment);
        }
    }

    @Test
    @DisplayName("The language is looked up before a form is worked on, and not in the middle of a payment")
    void whenAFormIsSent_thenTheLanguageIsAlreadyKnown() throws Exception {
        send(post("/requests").param("amount", "5").param("username", "boris99")
                .param("wallet", walletOf(anna).getId().toString()), anna);

        InOrder order = inOrder(userRepository);
        order.verify(userRepository).findLanguageById(anna.getId());
        order.verify(userRepository).findByUsername("boris99");
    }

    @Test
    @DisplayName("A field has an example in the same language, and keeps what was typed the way it was typed")
    void whenAFieldHasAnAmount_thenItIsWrittenInTheSameLanguage() throws Exception {
        assertThat(open(get("/transfers"), null, anna)).contains("placeholder=\"0.00\"");
        choose(anna, Language.GERMAN);

        assertThat(open(get("/transfers"), null, anna)).contains("placeholder=\"0,00\"");
        assertThat(open(transfer("1234,50", "nobody_1"), null, anna)).contains("value=\"1234,50\"");
    }

    @Test
    @DisplayName("What somebody has typed is not mistaken for a text with two meanings")
    void whenAReasonContainsABar_thenNothingIsCutOff() throws Exception {
        String html = open(transfer("5", "a|b"), null, anna);

        assertThat(html).contains("Nobody here is called a|b. Check the spelling.");
    }

    @Test
    @DisplayName("The page of an error has the same language, but does not need the database for it")
    void whenTheDatabaseIsGone_thenTheBrowserDecides() throws Exception {
        choose(anna, Language.BULGARIAN);
        doThrow(new DataAccessResourceFailureException("gone")).when(userRepository).findLanguageById(any());

        assertThat(open(get("/home"), GERMAN_BROWSER, anna)).contains("<html lang=\"de\"");
    }

    @Test
    @DisplayName("A form that is outdated is told about in the language that was chosen, although no page was reached")
    void whenAFormIsOutdated_thenItIsToldInTheLanguageThatWasChosen() throws Exception {
        choose(anna, Language.GERMAN);

        Object problem = mockMvc.perform(post("/wallets").with(csrf().useInvalidToken())
                .header(HttpHeaders.ACCEPT_LANGUAGE, "bg").with(user(as(anna, UserRole.USER))))
                .andReturn().getRequest().getSession().getAttribute("org.springframework.web.servlet.support"
                        + ".SessionFlashMapManager.FLASH_MAPS");

        assertThat(problem.toString()).contains("Die Seite war zu lange offen");
    }
}
