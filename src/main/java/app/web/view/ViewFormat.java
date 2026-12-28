package app.web.view;

import app.exchange.service.ExchangeRates;
import app.language.Language;
import app.language.Money;
import app.language.Text;
import app.language.Texts;
import app.pocket.model.SharedPocket;
import app.transaction.model.TransactionCategory;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import jakarta.servlet.http.Cookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.WebUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * How pages write money, names and dates in the language of whoever reads them. Templates reach it
 * as {@code @format}, so an amount reads the same wherever it appears.
 */
@Component("format")
public class ViewFormat {

    /** The avatar tints in tokens.css. */
    private static final int TONES = 6;

    private static final Currency EURO = Currency.getInstance("EUR");

    private static final char SPACE_THAT_DOES_NOT_BREAK = '\u00a0';

    private static final String HIDDEN = "••••";

    /** Amounts in an older notification, which was stored in English and as a whole. */
    private static final Pattern AMOUNT = Pattern.compile("(\\p{Sc}|\\p{L}\u00a0)[\\d,]+\\.\\d\\d");

    // Other languages have their own patterns in src/main/resources/texts
    private static final String TIME = "HH:mm";
    private static final String DATE = "d MMM yyyy";
    private static final String DAY_AND_MONTH = "d MMM";
    private static final String DAY_THIS_YEAR = "EEEE, d MMMM";
    private static final String DAY = "d MMMM yyyy";
    private static final String MONTH = "MMMM yyyy";

    private static String write(TemporalAccessor moment, String pattern) {
        return write(moment, pattern, Language.current());
    }

    private static String write(TemporalAccessor moment, String pattern, Language language) {
        return DateTimeFormatter.ofPattern(Texts.in(language, pattern), language.getLocale()).format(moment);
    }

    /** Somebody's own money. It is hidden while they want that, see {@link #isHiding()}. */
    public String money(BigDecimal amount, Currency currency) {
        return write(amount, currency, Language.current(), isHiding());
    }

    public String euro(BigDecimal amount) {
        return money(amount, EURO);
    }

    /** What everybody may see, like a price, or what somebody has just typed and is about to confirm. */
    public String exact(BigDecimal amount, Currency currency) {
        return write(amount, currency, Language.current(), false);
    }

    private static String write(BigDecimal amount, Currency currency, Language language, boolean hidden) {
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        String number = hidden ? HIDDEN : language.write(rounded.abs());

        return (rounded.signum() < 0 ? "-" : "") + withCurrency(number, currency, language);
    }

    private static String withCurrency(String number, Currency currency, Language language) {

        String symbol = currency.getSymbol(Locale.ENGLISH);

        if (language.isCurrencyLast()) {
            return number + SPACE_THAT_DOES_NOT_BREAK + symbol;
        }
        // "€12.00", but "CHF 12.00": a code would run into the number.
        String space = Character.isLetter(symbol.charAt(symbol.length() - 1))
                ? String.valueOf(SPACE_THAT_DOES_NOT_BREAK) : "";

        return symbol + space + number;
    }

    public String exact(BigDecimal euros) {
        return exact(euros, EURO);
    }

    /** "€50" for a round amount on a button. */
    public String whole(int amount, Currency currency) {
        return withCurrency(Language.current().write(BigDecimal.valueOf(amount)), currency, Language.current());
    }

    /**
     * What a notification says. It was written without knowing who would read it in which language.
     *
     * @param text    null in an older one
     * @param english the same for those
     */
    public String text(Text text, String english) {
        if (text != null) {
            return text(text);
        }
        return isHiding() ? AMOUNT.matcher(english).replaceAll("$1" + HIDDEN) : english;
    }

    public String text(Text text) {
        return write(text, Language.current(), isHiding());
    }

    /** With every amount, for whoever does not read it on a page. */
    public String inEnglish(Text text) {
        return write(text, Language.ENGLISH, false);
    }

    private static String write(Text text, Language language, boolean hidden) {
        return Texts.in(language, text.pattern(),
                text.values().stream().map(value -> write(value, language, hidden)).toArray());
    }

    private static Object write(Object value, Language language, boolean hidden) {
        if (value instanceof Text inside) {
            return write(inside, language, hidden);
        }
        if (value instanceof Money money) {
            return write(money.amount(), money.currency(), language, hidden);
        }
        if (value instanceof LocalDate day) {
            return write(day, DATE, language);
        }
        return value instanceof BigDecimal rate ? language.write(rate.stripTrailingZeros()) : value;
    }

    /** "Vault Zero, €36.03", the way a list of wallets has it. */
    public String wallet(Wallet wallet) {
        return Texts.of(wallet.getStatus() == WalletStatus.ACTIVE ? "%s, %s" : "%s, %s (frozen)",
                wallet.getNickname(), money(wallet.getBalance(), wallet.getCurrency()));
    }

    /** What somebody wrote to go with something, after a space. Nothing if they did not. */
    public String note(String note) {
        return note == null ? "" : " " + Texts.of("“%s”", note);
    }

    /** Whether no amounts should be on the screen. js/app.js keeps that in a cookie of the browser. */
    public boolean isHiding() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            // Nobody is looking: a notification is written, for example
            return false;
        }
        Cookie cookie = WebUtils.getCookie(attributes.getRequest(), "amounts");

        return cookie != null && "hidden".equals(cookie.getValue());
    }

    /** Templates may not call java.util.Currency themselves. */
    public String code(Currency currency) {
        return currency.getCurrencyCode();
    }

    /** "US Dollar (USD)" */
    public String name(Currency currency) {
        String name = currency.getDisplayName(Language.current().getLocale());

        return "%s (%s)".formatted(StringUtils.capitalize(name), currency.getCurrencyCode());
    }

    /** "1 EUR = 1.0695 USD" */
    public String rate(BigDecimal rate, Currency from, Currency to) {
        return exactRate(ExchangeRates.shorten(rate), from, to);
    }

    /** "1.0695" */
    public String rate(BigDecimal rate) {
        return exactRate(ExchangeRates.shorten(rate));
    }

    /** With every digit that somebody has typed. */
    public String exactRate(BigDecimal rate, Currency from, Currency to) {
        return "1 %s = %s %s".formatted(from, exactRate(rate), to);
    }

    public String exactRate(BigDecimal rate) {
        return Language.current().write(rate.stripTrailingZeros());
    }

    /** "1234.50", the way somebody types it into a field. There it can always be read. */
    public String typed(BigDecimal amount) {
        return amount == null ? null : Language.current().typed(amount);
    }

    /** "+1.2%", with the sign, for something that goes up and down. */
    public String change(BigDecimal percent) {
        return (percent.signum() > 0 ? "+" : "") + percent(percent);
    }

    /** "0.5%" */
    public String percent(Number percent) {
        return Texts.of("%s%%", Language.current().write(new BigDecimal(percent.toString())));
    }

    /** "34%" for 0.342 */
    public String share(Number share) {
        return percent(new BigDecimal(share.toString()).movePointRight(2).setScale(0, RoundingMode.HALF_UP));
    }

    /** The amount up to the decimal point, for a balance set in two sizes. */
    public String major(BigDecimal amount, Currency currency) {
        String full = money(amount, currency);
        return isHiding() ? full : full.substring(0, full.lastIndexOf(Language.current().getDecimalPoint()));
    }

    public String major(BigDecimal euros) {
        return major(euros, EURO);
    }

    public String minor(BigDecimal euros) {
        return minor(euros, EURO);
    }

    /** The decimal point and what follows it, which can be the currency as well. */
    public String minor(BigDecimal amount, Currency currency) {
        String full = money(amount, currency);
        return isHiding() ? "" : full.substring(full.lastIndexOf(Language.current().getDecimalPoint()));
    }

    /** "€30.00 goes back to Vault Zero, €5.00 to boris99 and €10.00 to clara_m.", or nothing if it is empty. */
    public String goesBack(SharedPocket shared) {
        return moneyBack(shared, "%s goes back to %s");
    }

    /** The same when it has happened. */
    public String wentBack(SharedPocket shared) {
        return moneyBack(shared, "%s went back to %s");
    }

    /** @param first how it begins. For the others, "%s to %s" is enough */
    private String moneyBack(SharedPocket shared, String first) {

        Wallet wallet = shared.pocket().getWallet();
        List<String> parts = new ArrayList<>();

        if (shared.getOfOwner().signum() > 0) {
            parts.add(Texts.of(first, money(shared.getOfOwner(), wallet.getCurrency()), wallet.getNickname()));
        }
        shared.getOwed().forEach(member -> parts.add(Texts.of(parts.isEmpty() ? first : "%s to %s",
                money(member.getRemaining(), wallet.getCurrency()), member.getPerson().getUsername())));

        return parts.isEmpty() ? "" : list(parts) + ".";
    }

    /** "bread, butter and jam" */
    public String list(List<String> things) {

        int last = things.size() - 1;

        return last < 1 ? String.join("", things)
                : Texts.of("%s and %s", String.join(", ", things.subList(0, last)), things.get(last));
    }

    /** With a space after every fourth sign, for those who have to type it somewhere else. */
    public String inFours(String text) {
        return text.replaceAll("(.{4})(?=.)", "$1 ");
    }

    /** First and last name give one letter each, a single name its first two. */
    public String initials(String name) {
        if (name == null || name.isBlank()) {
            return "?";
        }
        String[] words = name.trim().split("\\s+");
        String letters = words.length > 1
                ? firstLetters(words[0], 1) + firstLetters(words[words.length - 1], 1)
                : firstLetters(words[0], 2);
        return letters.toUpperCase(Locale.ROOT);
    }

    private String firstLetters(String word, int count) {
        return word.substring(0, word.offsetByCodePoints(0, Math.min(count, word.codePointCount(0, word.length()))));
    }

    /** One of the avatar tints, 1 to 6. The same name always gets the same one. */
    public int tone(String name) {
        // Without the mixing, hashCode() modulo 6 only adds up the characters.
        int mixed = (name == null ? 0 : name.hashCode()) * 1855 >>> 8;

        return mixed % TONES + 1;
    }

    /** BULGARIA reads as Bulgaria. */
    public String label(Enum<?> value) {
        if (value == null) {
            return "";
        }
        String words = value.name().replace('_', ' ');
        return Texts.of(words.charAt(0) + words.substring(1).toLowerCase(Locale.ROOT));
    }

    public String day(LocalDateTime moment) {
        return day(moment.toLocalDate(), LocalDate.now());
    }

    public String day(LocalDate day, LocalDate today) {
        if (day.equals(today)) {
            return Texts.of("Today");
        }
        if (day.equals(today.minusDays(1))) {
            return Texts.of("Yesterday");
        }
        return StringUtils.capitalize(write(day, day.getYear() == today.getYear() ? DAY_THIS_YEAR : DAY));
    }

    public String date(LocalDateTime moment) {
        return date(moment.toLocalDate());
    }

    public String date(LocalDate day) {
        return write(day, DATE);
    }

    public String shortDate(LocalDateTime moment) {
        return shortDate(moment.toLocalDate(), LocalDate.now());
    }

    /** "24 Dec", or "24 Dec 2025" if that is not this year. */
    public String shortDate(LocalDate day, LocalDate today) {
        return day.getYear() == today.getYear() ? dayAndMonth(day) : date(day);
    }

    /** "24 Dec", where the year is clear. */
    public String dayAndMonth(LocalDate day) {
        return write(day, DAY_AND_MONTH);
    }

    /** "December 2026" */
    public String month(YearMonth month) {
        return write(month, MONTH);
    }

    /** "December", for a heading. */
    public String nameOfMonth(Month month) {
        return StringUtils.capitalize(
                month.getDisplayName(TextStyle.FULL_STANDALONE, Language.current().getLocale()));
    }

    /** "1 to 26 December 2026", for two days of the same month. */
    public String period(LocalDate from, LocalDate to) {
        String last = write(to, DAY);

        return from.equals(to) ? last : Texts.of("%d to %s", from.getDayOfMonth(), last);
    }

    public String time(LocalDateTime moment) {
        return write(moment, TIME);
    }

    /** "today at 18:36", in the middle of a sentence. */
    public String moment(LocalDateTime moment) {
        LocalDate today = LocalDate.now();
        LocalDate day = moment.toLocalDate();

        if (day.isBefore(today.minusDays(1))) {
            return Texts.of("%s at %s", date(day), time(moment));
        }
        return Texts.of(day.equals(today) ? "today at %s" : "yesterday at %s", time(moment));
    }

    public String dateTime(LocalDateTime moment) {
        return date(moment) + ", " + time(moment);
    }

    /** The category that analytics and reports call by this name. */
    public TransactionCategory category(String label) {
        for (TransactionCategory category : TransactionCategory.values()) {
            if (category.getLabel().equals(label)) {
                return category;
            }
        }
        return TransactionCategory.OTHER;
    }
}
