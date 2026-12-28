package app.web;

import app.CommittedChanges;
import app.card.model.Card;
import app.card.model.Shop;
import app.card.service.CardService;
import app.exchange.DailyRatesUTest;
import app.exchange.client.EuropeanCentralBankClient;
import app.job.ExchangeRatesJob;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.security.UserData;
import app.twostep.model.AuthenticatorKey;
import app.twostep.service.TwoStepService;
import app.user.model.User;
import app.user.model.UserRole;
import app.web.view.RejectedForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * Anna uses everything there is, in Bulgarian, and has Bulgarian names for all that is hers. So a word with Latin
 * letters is one that nobody has translated.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "exchange.live=true",
        // Not the database of the other tests: their tables would be created anew while they need them
        "spring.datasource.url=jdbc:h2:mem:languages;DB_CLOSE_DELAY=-1"
})
public class MixedLanguagesTests extends CommittedChanges {

    private static final String BULGARIAN = "bg";

    private static final String FIREFOX =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:135.0) Gecko/20100101 Firefox/135.0";

    /** What is read out or shown, but does not stand between tags. */
    private static final Pattern ATTRIBUTE = Pattern.compile("\\s(?:aria-label|placeholder|title|alt|data-text)"
            + "=\"([^\"]+)\"|<input class=\"input[^>]*? value=\"([^\"]+)\"");

    /** Usernames have a digit in this test, and two capitals are the initials of a name. */
    private static final Pattern LATIN =
            Pattern.compile("(?<![\\w.@/-])(?![A-Z]{2}\\b)[A-Za-z][A-Za-z'’-]+(?![\\w@/])");

    /** "€12.50", "12.50" and “Taxi” are "12,50 €", "12,50" and „Taxi“ in Bulgarian. */
    private static final Pattern ENGLISH_SIGN = Pattern.compile("\\p{Sc}\\d|\\d\\.\\d|”");

    /** In German a space comes before "%" as well, but a point can be between the thousands. */
    private static final Pattern NOT_GERMAN =
            Pattern.compile("\\p{Sc}\\d|\\d\\.(\\d{1,2}|\\d{4,})(?!\\d)|”|\\d%");

    private static final Pattern RANDOM = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"
            + "|[A-Z2-7]{4}( [A-Z2-7]{4}){7}|(?<=translate=\"no\">)[^<]+");

    private static final String FILE = "/transactions/statement";

    /** The same in every language, like the names of the shops. */
    private static final Set<String> NAMES = Stream.concat(
            Stream.of("Smart", "Wallet", "Standard", "Premium", "Ultimate", "English", "Deutsch", "Firefox", "Windows",
                    "JavaScript", "PDF", "CSV", "https", "http", "EUR", "USD", "CHF", "GBP", "SEK", "JPY",
                    "PLN", "RON"),
            Stream.of(Shop.values()).flatMap(shop -> Stream.of(shop.getDisplayName().split("\\W+"))))
            .collect(Collectors.toSet());

    /** These lead on to another page at once. */
    private static final Set<String> NO_PAGES = Set.of("/", "/notifications/{id}");

    private static final LocalDate RATES_DATE = LocalDate.of(2026, 12, 24);

    private static final AuthenticatorKey KEY =
            new AuthenticatorKey("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @MockitoBean
    private EuropeanCentralBankClient centralBank;

    @Autowired
    private ExchangeRatesJob ratesJob;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping addresses;

    @Autowired
    private CardService cardService;

    @Autowired
    private PocketService pocketService;

    @Autowired
    private TwoStepService twoStepService;

    private final Set<String> opened = new TreeSet<>();

    private final Map<String, Set<String>> foreign = new TreeMap<>();

    /** What must not be on the pages. */
    private List<Pattern> rules = List.of(LATIN, ENGLISH_SIGN);

    private User anna;

    private User boris;

    private User clara;

    private MockHttpSession session;

    /* -------------------------------------------------------------- reading */

    private void read(String where, MvcResult result) throws Exception {

        String html = RANDOM.matcher(result.getResponse().getContentAsString()).replaceAll("");
        String shown = HtmlUtils.htmlUnescape(SignedInPages.text(html) + ATTRIBUTE.matcher(html).results()
                .map(found -> found.group(1) == null ? found.group(2) : found.group(1))
                .collect(Collectors.joining(" | ", " | ", "")));

        // The numbers in a file are for other programs
        rules.stream().filter(rule -> !where.equals(FILE) || rule == LATIN)
                .flatMap(rule -> rule.matcher(shown).results())
                .filter(found -> !NAMES.contains(found.group()))
                .forEach(found -> foreign.computeIfAbsent(where.replaceAll("[?].*", ""), page -> new TreeSet<>())
                        .add(around(found, shown)));
        opened.add(String.valueOf(result.getRequest()
                .getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)));
    }

    private static String around(MatchResult found, String text) {
        return text.substring(Math.max(0, found.start() - 30), Math.min(text.length(), found.end() + 30));
    }

    private String open(MockHttpServletRequestBuilder request, String where) throws Exception {
        MvcResult result = mockMvc.perform(request.header(HttpHeaders.ACCEPT_LANGUAGE, BULGARIAN)).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).as(where).isNull();
        read(where, result);

        return result.getResponse().getContentAsString();
    }

    private String open(String path) throws Exception {
        return open(get(path.replaceAll("#.*", "")).session(session), path.replaceAll(RANDOM.pattern(), "…"));
    }

    /** What the page has first of all that look like this. */
    private String find(String pattern, String path) throws Exception {
        return Pattern.compile(pattern).matcher(open(path)).results().findFirst().orElseThrow().group(1);
    }

    /* ---------------------------------------------------------------- doing */

    /** Anna sends a form, and reads the page that follows. */
    private String does(MockHttpServletRequestBuilder form) throws Exception {
        MvcResult sent = mockMvc.perform(form.session(session).with(csrf())).andReturn();
        waitForNotifications();
        assertAccepted(sent);
        open(sent.getResponse().getRedirectedUrl());

        return sent.getResponse().getRedirectedUrl();
    }

    /** Otherwise there would be less to read than there should be. */
    private static void assertAccepted(MvcResult sent) {
        String form = sent.getRequest().getRequestURI();
        RejectedForm rejected = (RejectedForm) sent.getFlashMap().getOrDefault(DialogForms.REJECTED, RejectedForm.NONE);
        assertThat(sent.getResponse().getRedirectedUrl()).as(form).isNotNull().isNotEqualTo("/error");
        assertThat(rejected.getErrors()).as(form).isEmpty();
        assertThat(sent.getFlashMap().get(DialogForms.PROBLEM)).as(form).isNull();
    }

    /** The same for a form that is turned down. */
    private void fails(MockHttpServletRequestBuilder form) throws Exception {
        MvcResult sent = mockMvc.perform(form.session(session).with(csrf())).andReturn();
        waitForNotifications();
        String where = "refused: " + sent.getRequest().getRequestURI().replaceAll(RANDOM.pattern(), "…");
        String next = sent.getResponse().getRedirectedUrl();
        if (next == null) {
            read(where, sent);
        } else {
            open(get(next.replaceAll("#.*", "")).session(session), where);
        }
    }

    /** Somebody else does something that Anna will see. */
    private void does(User person, MockHttpServletRequestBuilder form) throws Exception {
        MvcResult sent = mockMvc.perform(form.with(csrf()).with(user(new UserData(person.getId(),
                person.getUsername(), "", UserRole.USER, true)))).andReturn();
        waitForNotifications();
        assertAccepted(sent);
    }

    private String wallet(String name) {
        return userService.getById(anna.getId()).getWallets().stream()
                .filter(wallet -> wallet.getNickname().equals(name)).findFirst().orElseThrow().getId().toString();
    }

    private String wallet(User person) {
        return walletOf(person).toString();
    }

    private String card(String name) {
        return "/cards/" + cardService.getAll(anna.getId()).stream()
                .filter(card -> card.getName().equals(name)).map(Card::getId).findFirst().orElseThrow();
    }

    private String pocket(User owner, String name) {
        return "/pockets/" + pocketService.getAll(owner.getId()).stream()
                .filter(pocket -> pocket.getName().equals(name)).map(Pocket::getId).findFirst().orElseThrow();
    }

    /* ------------------------------------------------------ what there is */

    private void openWallets() throws Exception {
        does(put("/wallets/" + walletOf(anna) + "/nickname").param("nickname", "Основен"));
        does(post("/wallets/" + walletOf(anna) + "/top-ups").param("amount", "2500,5"));
        does(post("/subscriptions").param("subscriptionType", "ULTIMATE").param("period", "MONTHLY")
                .param("walletId", wallet("Основен")));
        does(post("/wallets").param("nickname", "Цюрих").param("currency", "CHF"));
        does(post("/wallets").param("nickname", "Почивка").param("currency", "USD"));
        String exchange = "/exchange?amount=100&from=%s&to=%s".formatted(wallet("Основен"), wallet("Почивка"));
        fails(post(exchange));
        does(post(exchange).param("quoted", find("name=\"quoted\" value=\"([0-9.]+)\"", exchange)));
        does(post("/exchange/alerts").param("from", wallet("Основен")).param("to", wallet("Почивка"))
                .param("rate", "1,25"));
        does(post("/exchange/orders").param("from", wallet("Основен")).param("to", wallet("Почивка"))
                .param("amount", "50").param("rate", "1,3"));
        does(post("/wallets/shared").param("nickname", "Дом").param("currency", "EUR").param("username", "boris99"));
        does(boris, put("/wallets/" + wallet("Дом") + "/membership"));
        does(boris, post("/wallets/" + wallet("Дом") + "/top-ups").param("amount", "80"));
        does(clara, post("/wallets/shared").param("nickname", "Вила").param("currency", "EUR")
                .param("username", "anna2026"));
        does(patch("/wallets/" + wallet("Цюрих") + "/frozen").param("frozen", "true"));
    }

    private void payWithCards() throws Exception {
        does(post("/budgets").param("amount", "500"));
        does(post("/budgets").param("category", "GROCERIES").param("amount", "50,5"));
        does(post("/budgets").param("category", "ENTERTAINMENT").param("amount", "5"));
        for (String name : List.of("Пътуване", "Еднократна", "Стара")) {
            does(post("/cards").param("name", name).param("wallet", wallet("Основен")).param("colour", "IRIS")
                    .param("singleUse", String.valueOf(name.equals("Еднократна"))));
        }
        does(put(card("Пътуване") + "/limit").param("limit", "60"));
        does(post(card("Пътуване") + "/payments").param("shop", "CORNER_MARKET").param("amount", "45,17"));
        does(post(card("Пътуване") + "/payments").param("shop", "MAGPIE_MUSIC").param("amount", "9,99")
                .param("frequency", "MONTHLY"));
        does(post(card("Пътуване") + "/payments").param("shop", "CINEMA_LUMEN").param("amount", "30"));
        for (int i = 0; i < 2; i++) {
            does(post(card("Еднократна") + "/payments").param("shop", "PAPER_AND_PEN").param("amount", "3"));
        }
        does(patch(card("Стара") + "/frozen").param("frozen", "true"));
        does(post(card("Стара") + "/payments").param("shop", "CITY_TRAM").param("amount", "2"));
        does(patch("/cards/shops/TOWN_ENERGY").param("blocked", "true"));
        String payment = find("href=\"(/transactions/[0-9a-f-]{36})", "/transactions?category=GROCERIES");
        does(put(payment + "/category").param("category", "SHOPPING").param("all", "true"));
    }

    private void saveInPockets() throws Exception {
        String date = LocalDate.now().plusMonths(6).toString();
        does(post("/pockets").param("name", "Море").param("wallet", wallet("Основен"))
                .param("targetAmount", "1600").param("targetDate", date));
        String sea = pocket(anna, "Море");
        does(post(sea + "/deposits").param("amount", "75,25"));
        does(patch(sea + "/round-ups").param("on", "true"));
        does(patch(sea + "/round-ups/times").param("times", "2"));
        does(put(sea + "/saving").param("amount", "20").param("frequency", "WEEKLY")
                .param("firstDay", LocalDate.now().plusDays(2).toString()));
        does(post(sea + "/members").param("username", "boris99"));
        does(boris, put(sea + "/membership"));
        does(boris, post(sea + "/contributions").param("amount", "6").param("wallet", wallet(boris)));
        does(post(sea + "/withdrawals").param("amount", "77"));
        does(post(card("Пътуване") + "/payments").param("shop", "NOODLE_HOUSE").param("amount", "1,3"));
        for (String name : List.of("Колело", "Палатка")) {
            does(boris, post("/pockets").param("name", name).param("wallet", wallet(boris))
                    .param("targetAmount", "90"));
            does(boris, post(pocket(boris, name) + "/members").param("username", "anna2026"));
        }
        does(put(pocket(boris, "Колело") + "/membership"));
        does(post(pocket(boris, "Колело") + "/contributions").param("amount", "5").param("wallet", wallet("Основен")));
    }

    private void payOthers() throws Exception {
        for (String person : List.of("boris99", "clara_1", "dora2026", "emil_77", "filip_8", "galina9")) {
            does(post("/transfers").param("walletId", wallet("Основен")).param("recipientUsername", person)
                    .param("amount", "11").param("note", "Обяд"));
        }
        fails(post("/transfers").param("walletId", wallet("Основен")).param("recipientUsername", "boris99")
                .param("amount", "99999"));
        fails(post("/transfers").param("walletId", wallet("Основен")).param("recipientUsername", "nobody_1")
                .param("amount", "1234,5"));
        does(boris, post("/transfers").param("walletId", wallet(boris)).param("recipientUsername", "anna2026")
                .param("amount", "2.22").param("note", "Кафе"));
        does(clara, post("/requests").param("username", "anna2026").param("amount", "4")
                .param("wallet", wallet(clara)));
        does(patch("/requests/" + find("/requests/([0-9a-f-]{36})/declined", "/requests") + "/declined"));
        does(boris, post("/requests").param("username", "anna2026").param("amount", "8.88").param("note", "Такси")
                .param("wallet", wallet(boris)));
        does(post("/requests").param("username", "boris99").param("amount", "7,77").param("wallet", wallet("Почивка")));
        does(post("/requests").param("username", "clara_1").param("amount", "3").param("wallet", wallet("Основен")));
        does(patch("/requests/" + find("/requests/([0-9a-f-]{36})/cancelled", "/requests") + "/cancelled"));
        does(post("/requests/split").param("amount", "30").param("people", "boris99, clara_1")
                .param("wallet", wallet("Основен")).param("note", "Вечеря"));
        for (String often : List.of("ONCE", "MONTHLY")) {
            does(post("/scheduled").param("username", "boris99").param("amount", "19").param("frequency", often)
                    .param("wallet", wallet("Основен")).param("firstDay", LocalDate.now().plusDays(3).toString()));
        }
        does(patch(find("(/scheduled/[0-9a-f-]{36}/paused)", "/scheduled")).param("paused", "true"));
    }

    private String shareBills() throws Exception {
        does(clara, post("/groups").param("name", "Рим").param("currency", "EUR").param("people", "anna2026"));
        String group = does(post("/groups").param("name", "Виена").param("currency", "USD")
                .param("people", "boris99, clara_1, dora2026"));
        does(boris, put(group + "/membership"));
        does(clara, put(group + "/membership"));
        List<String> members = Pattern.compile("name=\"people\" value=\"([0-9a-f-]{36})\"")
                .matcher(open(group + "/bill")).results().map(member -> member.group(1)).toList();
        assertThat(members).hasSize(3);
        for (User payer : List.of(boris, clara)) {
            MockHttpServletRequestBuilder bill = post(group + "/bill").param("amount", "30")
                    .param("description", "Музей").param("paidBy", members.get(payer == boris ? 1 : 2));
            members.forEach(member -> bill.param("people", member));
            does(payer, bill);
        }
        does(post(group + "/bill").param("amount", "12,5").param("description", "Билети")
                .param("paidBy", members.get(0)).param("people", members.toArray(String[]::new)));
        String debt = find("(/groups/[0-9a-f-]{36}/members/[0-9a-f-]{36})/payment", group);
        does(post(debt + "/payment").param("wallet", wallet("Почивка")).param("ratesDate", RATES_DATE.toString())
                .param("amount", find("name=\"amount\" value=\"([0-9.]+)\"", group)));
        return group;
    }

    /* ---------------------------------------------------------------- test */

    @Test
    @DisplayName("No page mixes two languages, and none has been forgotten here")
    void whenSomebodyReadsBulgarian_thenEveryPageIsInBulgarian() throws Exception {
        when(centralBank.getDailyRates())
                .thenReturn(DailyRatesUTest.published(RATES_DATE, "1.0695").getBytes(StandardCharsets.UTF_8));
        when(centralBank.getRecentRates()).thenReturn(DailyRatesUTest.published(Map.of(RATES_DATE, "1.0695",
                RATES_DATE.minusDays(1), "1.0682", RATES_DATE.minusDays(2), "1.0701"))
                .getBytes(StandardCharsets.UTF_8));
        ratesJob.update();
        for (String person : List.of("dora2026", "emil_77", "filip_8", "galina9")) {
            register(person);
        }
        anna = register("anna2026");
        boris = register("boris99");
        clara = register("clara_1");
        userService.switchRole(anna.getId());
        session = new MockHttpSession();
        mockMvc.perform(post("/login").session(session).with(csrf()).header(HttpHeaders.USER_AGENT, FIREFOX)
                .param("username", "anna2026").param("password", "123123")).andExpect(redirectedUrl("/home"));

        walletService.rename(anna, walletOf(anna), "Основен");
        String profile = "/users/" + anna.getId() + "/profile";
        does(put(profile).param("language", "BULGARIAN").param("firstName", "Анна").param("lastName", "Петрова"));
        openWallets();
        payWithCards();
        saveInPockets();
        payOthers();
        String group = shareBills();
        does(post("/security/two-step").param("password", "123123"));

        List<String> pages = Stream.concat(Stream.of("/home", "/wallets", "/cards", "/pockets", "/transfers",
                "/requests", "/requests/split?amount=30&people=boris99", "/requests/link?asked=12.5&note=Наем",
                "/scheduled", "/groups", group, group + "/bill", "/exchange?amount=10", "/transactions",
                "/transactions?q=нищо", "/analytics", "/analytics?period=THIS_YEAR", "/budgets", "/subscriptions",
                "/subscriptions/history", "/notifications", "/security", "/security/two-step", "/close-account",
                "/users", "/reports", profile, "/users/" + boris.getId() + "/profile", FILE, "/nowhere",
                "/wallets/" + wallet("Основен") + "/statement", "/wallets/" + wallet("Дом") + "/statement"),
                Pattern.compile("href=\"(/transactions/[0-9a-f-]{36})").matcher(open("/transactions")).results()
                        .map(payment -> payment.group(1))).toList();
        for (String page : pages) {
            open(page);
        }
        twoStepService.turnOn(boris.getId(), KEY, KEY.codeFor(AuthenticatorKey.stepAt(Instant.now())));
        MockHttpSession halfway = new MockHttpSession();
        mockMvc.perform(post("/login").session(halfway).with(csrf()).param("username", "boris99")
                .param("password", "123123"));
        open(get("/login/code").session(halfway), "/login/code");
        twoStepService.turnOff(boris.getId(), "123123");
        for (String page : List.of("/login", "/register", "/pay?to=boris99&asked=12.5&currency=EUR")) {
            open(get(page), page);
        }

        rules = List.of(NOT_GERMAN);
        does(put(profile).param("language", "GERMAN"));
        for (String page : pages) {
            open(page);
        }

        assertThat(foreign).isEmpty();
        assertThat(opened).containsAll(addresses.getHandlerMethods().keySet().stream()
                .filter(address -> address.getMethodsCondition().getMethods().contains(RequestMethod.GET))
                .flatMap(address -> address.getPatternValues().stream())
                .filter(address -> !NO_PAGES.contains(address)).toList());
    }
}
