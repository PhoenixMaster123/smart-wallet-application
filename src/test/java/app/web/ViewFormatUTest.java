package app.web;

import app.language.Language;
import app.language.Money;
import app.language.Text;
import app.user.model.Country;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import app.web.view.ViewFormat;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class ViewFormatUTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");

    private final ViewFormat format = new ViewFormat();

    @Test
    @DisplayName("A period names its month once, and a single day is not a period")
    void whenPeriod_thenFirstAndLastDay() {
        LocalDate first = LocalDate.of(2026, 2, 1);

        assertThat(format.period(first, first.plusDays(27))).isEqualTo("1 to 28 February 2026");
        assertThat(format.period(first.plusDays(4), first.plusDays(5))).isEqualTo("5 to 6 February 2026");
        assertThat(format.period(first, first)).isEqualTo("1 February 2026");
        assertThat(format.month(YearMonth.of(2026, 2))).isEqualTo("February 2026");
    }

    @Test
    @DisplayName("Money always shows its currency, two decimals and grouped thousands")
    void whenMoney_thenSymbolGroupingAndTwoDecimals() {
        assertThat(format.money(new BigDecimal("1234.5"), EUR)).isEqualTo("€1,234.50");
        assertThat(format.money(BigDecimal.ZERO, EUR)).isEqualTo("€0.00");
        assertThat(format.money(new BigDecimal("-8.39"), EUR)).isEqualTo("-€8.39");
        assertThat(format.money(new BigDecimal("12"), Currency.getInstance("CHF"))).isEqualTo("CHF\u00a012.00");
    }

    @Test
    @DisplayName("A rate has five digits that count, however small it is")
    void whenRate_thenBothCurrenciesAreNamed() {
        Currency sek = Currency.getInstance("SEK");

        assertThat(format.rate(new BigDecimal("11.23800000"), EUR, sek)).isEqualTo("1 EUR = 11.238 SEK");
        assertThat(format.rate(new BigDecimal("0.08898381"), sek, EUR)).isEqualTo("1 SEK = 0.088984 EUR");
        assertThat(format.rate(new BigDecimal("10.00000000"), EUR, sek)).isEqualTo("1 EUR = 10 SEK");
        assertThat(format.rate(new BigDecimal("0.08898381"))).isEqualTo("0.088984");
    }

    @Test
    @DisplayName("What somebody has typed is shown with all of its digits, but without zeros at the end")
    void whenExactRate_thenNothingIsRounded() {
        assertThat(format.exactRate(new BigDecimal("1.069512"))).isEqualTo("1.069512");
        assertThat(format.exactRate(new BigDecimal("1.100000"), EUR, Currency.getInstance("USD")))
                .isEqualTo("1 EUR = 1.1 USD");
    }

    @Test
    void whenChange_thenItSaysWhetherItIsMoreOrLess() {
        assertThat(format.change(new BigDecimal("1.2"))).isEqualTo("+1.2%");
        assertThat(format.change(new BigDecimal("-0.8"))).isEqualTo("-0.8%");
        assertThat(format.change(new BigDecimal("0.0"))).isEqualTo("0.0%");
    }

    @Test
    @DisplayName("The two parts of a balance add up to the whole, so they can be set in different sizes")
    void whenMajorAndMinor_thenTogetherTheyAreTheFullAmount() {
        BigDecimal balance = new BigDecimal("20345.07");

        assertThat(format.major(balance, EUR)).isEqualTo("€20,345");
        assertThat(format.minor(balance, EUR)).isEqualTo(".07");
    }

    @Test
    void whenInFours_thenThereAreSpacesBetweenTheGroupsOnly() {
        assertThat(format.inFours("GEZDGNBVGY3T")).isEqualTo("GEZD GNBV GY3T");
        assertThat(format.inFours("GEZDG")).isEqualTo("GEZD G");
        assertThat(format.inFours("")).isEmpty();
    }

    @Test
    void whenInitials_thenFirstAndLastNameOrTheStartOfAUsername() {
        assertThat(format.initials("Viktor Todorov")).isEqualTo("VT");
        assertThat(format.initials("Anna Maria Petrova")).isEqualTo("AP");
        assertThat(format.initials("ivan123")).isEqualTo("IV");
        assertThat(format.initials("Х")).isEqualTo("Х");
        assertThat(format.initials("  ")).isEqualTo("?");
        assertThat(format.initials(null)).isEqualTo("?");
    }

    @Test
    @DisplayName("A person keeps the same avatar colour everywhere, and it is always one that exists")
    void whenTone_thenStableAndWithinThePalette() {
        for (String name : new String[] {"ivan123", "Vik1234", "polygenelubricants", "", "Мария"}) {
            assertThat(format.tone(name)).isBetween(1, 6).isEqualTo(format.tone(name));
        }
        assertThat(format.tone(null)).isBetween(1, 6);
    }

    @Test
    void whenLabel_thenAnEnumConstantReadsLikeAWord() {
        assertThat(format.label(Country.BULGARIA)).isEqualTo("Bulgaria");
        assertThat(format.label(null)).isEmpty();
    }

    private static void openPageWith(Cookie... cookies) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(cookies);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static void readIn(Language language) {
        LocaleContextHolder.setLocale(language.getLocale());
    }

    @AfterEach
    void closePage() {
        RequestContextHolder.resetRequestAttributes();
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("In German the currency is behind the amount, a comma before the cents and a dot at the thousands")
    void whenGerman_thenNumbersAreWrittenTheGermanWay() {
        readIn(Language.GERMAN);

        assertThat(format.money(new BigDecimal("1234.5"), EUR)).isEqualTo("1.234,50\u00a0€");
        assertThat(format.money(new BigDecimal("-8.39"), USD)).isEqualTo("-8,39\u00a0$");
        assertThat(format.money(new BigDecimal("12"), Currency.getInstance("CHF"))).isEqualTo("12,00\u00a0CHF");
        assertThat(format.major(new BigDecimal("1234.5"))).isEqualTo("1.234");
        assertThat(format.minor(new BigDecimal("1234.5"))).isEqualTo(",50\u00a0€");
        assertThat(format.whole(1000, EUR)).isEqualTo("1.000\u00a0€");
        assertThat(format.rate(new BigDecimal("11.23800000"), EUR, USD)).isEqualTo("1 EUR = 11,238 USD");
        assertThat(format.percent(new BigDecimal("0.5"))).isEqualTo("0,5\u00a0%");
        assertThat(format.change(new BigDecimal("1.2"))).isEqualTo("+1,2\u00a0%");
    }

    @Test
    @DisplayName("In Bulgarian the thousands are only set apart from five digits on")
    void whenBulgarian_thenNumbersAreWrittenTheBulgarianWay() {
        readIn(Language.BULGARIAN);

        assertThat(format.money(new BigDecimal("1234.5"), EUR)).isEqualTo("1234,50\u00a0€");
        assertThat(format.money(new BigDecimal("1234567.8"), EUR)).isEqualTo("1\u00a0234\u00a0567,80\u00a0€");
        assertThat(format.major(new BigDecimal("12345.6"))).isEqualTo("12\u00a0345");
        assertThat(format.percent(80)).isEqualTo("80%");
    }

    @Test
    @DisplayName("In a field, an amount has the comma of the language, but nothing between its thousands")
    void whenTyped_thenItIsWrittenTheWayPeopleTypeIt() {
        assertThat(format.typed(new BigDecimal("1234.50"))).isEqualTo("1234.50");

        readIn(Language.GERMAN);

        assertThat(format.typed(new BigDecimal("1234.50"))).isEqualTo("1234,50");
        assertThat(format.typed(new BigDecimal("12345"))).isEqualTo("12345");
        assertThat(format.typed(null)).isNull();
    }

    @Test
    @DisplayName("Hidden amounts keep their currency where the language has it")
    void whenAmountsAreHiddenInAnotherLanguage_thenOnlyTheCurrencyIsLeft() {
        readIn(Language.GERMAN);
        openPageWith(new Cookie("amounts", "hidden"));

        assertThat(format.euro(new BigDecimal("-1234.5"))).isEqualTo("-••••\u00a0€");
        assertThat(format.major(BigDecimal.TEN) + format.minor(BigDecimal.TEN)).isEqualTo("••••\u00a0€");
        assertThat(format.exact(new BigDecimal("1234.5"))).isEqualTo("1.234,50\u00a0€");
    }

    @Test
    @DisplayName("Dates are written the way each language does it")
    void whenOtherLanguages_thenDatesAreWrittenTheirWay() {
        LocalDate day = LocalDate.of(2026, 12, 7);
        LocalDate christmas = LocalDate.of(2026, 12, 25);
        LocalDate today = LocalDate.now();

        readIn(Language.GERMAN);

        assertThat(format.date(day)).isEqualTo("7. Dez. 2026");
        assertThat(format.dayAndMonth(day)).isEqualTo("7. Dez.");
        assertThat(format.day(day, christmas)).isEqualTo("Montag, 7. Dezember");
        assertThat(format.day(day, christmas.plusYears(1))).isEqualTo("7. Dezember 2026");
        assertThat(format.day(day, day)).isEqualTo("Heute");
        assertThat(format.month(YearMonth.of(2026, 12))).isEqualTo("Dezember 2026");
        assertThat(format.nameOfMonth(Month.DECEMBER)).isEqualTo("Dezember");
        assertThat(format.period(day, christmas)).isEqualTo("7. bis 25. Dezember 2026");
        assertThat(format.moment(day.minusYears(1).atTime(18, 36))).isEqualTo("am 7. Dez. 2025 um 18:36");
        assertThat(format.moment(today.atTime(9, 5))).isEqualTo("heute um 09:05");

        readIn(Language.BULGARIAN);

        assertThat(format.date(day)).isEqualTo("7 дек 2026");
        assertThat(format.dayAndMonth(day)).isEqualTo("7 дек");
        assertThat(format.day(day, christmas)).isEqualTo("Понеделник, 7 декември");
        assertThat(format.day(day, christmas.plusYears(1))).isEqualTo("7 декември 2026 г.");
        assertThat(format.day(christmas.minusDays(1), christmas)).isEqualTo("Вчера");
        assertThat(format.month(YearMonth.of(2026, 12))).isEqualTo("декември 2026 г.");
        assertThat(format.nameOfMonth(Month.DECEMBER)).isEqualTo("Декември");
        assertThat(format.period(day, christmas)).isEqualTo("7 до 25 декември 2026 г.");
        assertThat(format.moment(day.minusYears(1).atTime(18, 36))).isEqualTo("на 7 дек 2025 в 18:36");
        assertThat(format.moment(today.minusDays(1).atTime(9, 5))).isEqualTo("вчера в 09:05");
    }

    @Test
    @DisplayName("What is told now is read later, by somebody whose language only the page knows")
    void whenSomethingWasWrittenForSomebody_thenItIsInTheirLanguage() {
        Text sent = Text.of("%s sent you %s", "boris99", new Money(new BigDecimal("1234.5"), EUR));

        assertThat(format.text(sent, "old")).isEqualTo("boris99 sent you €1,234.50");

        readIn(Language.GERMAN);

        assertThat(format.text(sent, "old")).isEqualTo("boris99 hat dir 1.234,50\u00a0€ gesendet");
        assertThat(format.text(null, "boris99 sent you €2.22")).isEqualTo("boris99 sent you €2.22");
        assertThat(format.inEnglish(sent)).isEqualTo("boris99 sent you €1,234.50");
    }

    @Test
    @DisplayName("Dates, rates and other texts in a text are in the language of the reader, too")
    void whenATextHasOtherValues_thenTheyAreWrittenLikeEverywhere() {
        Text text = Text.of("%s and %s", LocalDate.of(2026, 12, 7),
                Text.of("%s to %s", new BigDecimal("1.069500"), Text.of("Yesterday")));

        assertThat(format.inEnglish(text)).isEqualTo("7 Dec 2026 and 1.0695 to Yesterday");

        readIn(Language.GERMAN);

        assertThat(format.text(text, "old")).isEqualTo("7. Dez. 2026 und 1,0695 an Gestern");
    }

    @Test
    @DisplayName("A list has its last word in the language of the reader")
    void whenThingsAreListed_thenTheLastTwoAreJoined() {
        assertThat(format.list(List.of())).isEmpty();
        assertThat(format.list(List.of("bread"))).isEqualTo("bread");
        assertThat(format.list(List.of("bread", "jam"))).isEqualTo("bread and jam");
        assertThat(format.list(List.of("bread", "butter", "jam"))).isEqualTo("bread, butter and jam");

        readIn(Language.BULGARIAN);

        assertThat(format.list(List.of("bread", "butter", "jam"))).isEqualTo("bread, butter и jam");
    }

    @Test
    @DisplayName("A wallet in a list comes with what is in it, and with the reason why it cannot pay")
    void whenAWalletIsInAList_thenItsBalanceIsThere() {
        Wallet wallet = Wallet.builder().nickname("Vault Zero").balance(new BigDecimal("36.03")).currency(EUR)
                .status(WalletStatus.ACTIVE).build();

        assertThat(format.wallet(wallet)).isEqualTo("Vault Zero, €36.03");

        wallet.setStatus(WalletStatus.INACTIVE);

        assertThat(format.wallet(wallet)).isEqualTo("Vault Zero, €36.03 (frozen)");
    }

    @Test
    void whenThereIsANote_thenItIsQuoted() {
        assertThat(format.note("Pizza night")).isEqualTo(" “Pizza night”");
        assertThat(format.note(null)).isEmpty();

        readIn(Language.GERMAN);

        assertThat(format.note("Pizza night")).isEqualTo(" „Pizza night“");
    }

    @Test
    @DisplayName("With hidden amounts only the currency and the sign are left, but prices stay")
    void whenAmountsAreHidden_thenOnlyPricesCanBeRead() {
        Currency euro = Currency.getInstance("EUR");
        openPageWith(new Cookie("theme", "dark"), new Cookie("amounts", "hidden"));

        assertThat(format.isHiding()).isTrue();
        assertThat(format.euro(new BigDecimal("1234.5"))).isEqualTo("€••••");
        assertThat(format.money(new BigDecimal("-3"), Currency.getInstance("USD"))).isEqualTo("-$••••");
        assertThat(format.money(BigDecimal.ZERO, Currency.getInstance("CHF"))).isEqualTo("CHF\u00a0••••");
        assertThat(format.major(new BigDecimal("1234.5"), euro) + format.minor(new BigDecimal("1234.5"), euro))
                .isEqualTo("€••••");
        assertThat(format.exact(new BigDecimal("1234.5"))).isEqualTo("€1,234.50");
        assertThat(format.whole(1000, Currency.getInstance("JPY"))).isEqualTo("¥1,000");
        assertThat(format.text(null, "You have spent €1,234.50 of CHF\u00a0300.00 in 2026, or 72%, on 1 Jan 2027"))
                .isEqualTo("You have spent €•••• of CHF\u00a0•••• in 2026, or 72%, on 1 Jan 2027");
        assertThat(format.text(Text.of("%s sent you %s", "€5.00", new Money(new BigDecimal("2.22"), euro)), "old"))
                .isEqualTo("€5.00 sent you €••••");
        assertThat(format.inEnglish(Text.of("%s sent you %s", "boris99", new Money(new BigDecimal("2.22"), euro))))
                .isEqualTo("boris99 sent you €2.22");
    }

    @Test
    void whenNobodyLooks_orNothingIsHidden_thenAmountsAreThere() {
        String text = "boris99 sent you €2.22";
        assertThat(format.text(null, text)).isEqualTo(text);
        assertThat(format.euro(new BigDecimal("2.22"))).isEqualTo("€2.22");

        openPageWith();
        assertThat(format.isHiding()).isFalse();
        openPageWith(new Cookie("amounts", "shown"));
        assertThat(format.isHiding()).isFalse();
        assertThat(format.text(null, text)).isEqualTo(text);
        assertThat(format.major(new BigDecimal("2.22")) + format.minor(new BigDecimal("2.22"))).isEqualTo("€2.22");
        assertThat(format.whole(50, Currency.getInstance("EUR"))).isEqualTo("€50");
    }

    @Test
    void whenMoment_thenItFitsIntoASentence() {
        LocalDate today = LocalDate.now();

        assertThat(format.moment(today.atTime(9, 5))).isEqualTo("today at 09:05");
        assertThat(format.moment(today.minusDays(1).atTime(18, 36))).isEqualTo("yesterday at 18:36");
        assertThat(format.moment(LocalDateTime.of(2025, 12, 31, 0, 0))).isEqualTo("31 Dec 2025 at 00:00");
        assertThat(format.moment(today.minusDays(2).atTime(12, 0)))
                .isEqualTo(format.date(today.minusDays(2)) + " at 12:00");
    }

    @Test
    @DisplayName("Recent days have names, and the year only appears once it is needed")
    void whenDay_thenTodayYesterdayOrTheDate() {
        LocalDate today = LocalDate.of(2026, 12, 25);

        assertThat(format.day(today, today)).isEqualTo("Today");
        assertThat(format.day(today.minusDays(1), today)).isEqualTo("Yesterday");
        assertThat(format.day(LocalDate.of(2026, 12, 7), today)).isEqualTo("Monday, 7 December");
        assertThat(format.day(LocalDate.of(2025, 12, 31), today)).isEqualTo("31 December 2025");
    }

    @Test
    void whenDateAndTime_thenShortAndUnambiguous() {
        LocalDateTime moment = LocalDateTime.of(2026, 1, 5, 7, 4);

        assertThat(format.date(moment)).isEqualTo("5 Jan 2026");
        assertThat(format.time(moment)).isEqualTo("07:04");
        assertThat(format.dateTime(moment)).isEqualTo("5 Jan 2026, 07:04");
        assertThat(format.dayAndMonth(moment.toLocalDate())).isEqualTo("5 Jan");
    }

    @Test
    @DisplayName("A short date names the year only if it is not this one")
    void whenItIsAnotherYear_thenAShortDateNamesIt() {
        LocalDate today = LocalDate.of(2026, 12, 24);

        assertThat(format.shortDate(LocalDate.of(2026, 1, 5), today)).isEqualTo("5 Jan");
        assertThat(format.shortDate(LocalDate.of(2025, 12, 31), today)).isEqualTo("31 Dec 2025");
        assertThat(format.shortDate(LocalDate.of(2027, 1, 1), today)).isEqualTo("1 Jan 2027");
    }
}
