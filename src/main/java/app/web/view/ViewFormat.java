package app.web.view;

import app.exchange.service.ExchangeRates;
import app.pocket.model.SharedPocket;
import app.transaction.model.TransactionCategory;
import app.wallet.model.Wallet;
import jakarta.servlet.http.Cookie;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.WebUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * How pages write money, names and dates. Templates reach it as {@code @format},
 * so an amount reads the same wherever it appears.
 */
@Component("format")
public class ViewFormat {

    /** The avatar tints in tokens.css. */
    private static final int TONES = 6;

    private static final Currency EURO = Currency.getInstance("EUR");

    /** What exact() writes: the symbol, or a code with a space that does not break, and the number. */
    private static final Pattern AMOUNT = Pattern.compile("(\\p{Sc}|\\p{L}\u00a0)[\\d,]+\\.\\d\\d");

    private static final DateTimeFormatter TIME = pattern("HH:mm");
    private static final DateTimeFormatter DATE = pattern("d MMM yyyy");
    private static final DateTimeFormatter DAY_AND_MONTH = pattern("d MMM");
    private static final DateTimeFormatter DAY_THIS_YEAR = pattern("EEEE, d MMMM");
    private static final DateTimeFormatter DAY = pattern("d MMMM yyyy");
    private static final DateTimeFormatter MONTH = pattern("MMMM yyyy");

    private static DateTimeFormatter pattern(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH);
    }

    /** Somebody's own money. It is hidden while they want that, see {@link #isHiding()}. */
    public String money(BigDecimal amount, Currency currency) {
        return masked(exact(amount, currency));
    }

    public String euro(BigDecimal amount) {
        return money(amount, EURO);
    }

    /** What everybody may see, like a price, or what somebody has just typed and is about to confirm. */
    public String exact(BigDecimal amount, Currency currency) {
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        String symbol = currency.getSymbol(Locale.ENGLISH);
        // "€12.00", but "CHF 12.00": a code would run into the number.
        String space = Character.isLetter(symbol.charAt(symbol.length() - 1)) ? "\u00a0" : "";
        String number = String.format(Locale.ENGLISH, "%,.2f", rounded.abs());

        return (rounded.signum() < 0 ? "-" : "") + symbol + space + number;
    }

    public String exact(BigDecimal euros) {
        return exact(euros, EURO);
    }

    /** "€50" for a round amount on a button. */
    public String whole(int amount, Currency currency) {
        return exact(BigDecimal.valueOf(amount), currency).replace(".00", "");
    }

    /** A text that was written with exact amounts, like the one of a notification. */
    public String masked(String text) {
        return isHiding() ? AMOUNT.matcher(text).replaceAll("$1••••") : text;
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
        return "%s (%s)".formatted(currency.getDisplayName(Locale.ENGLISH), currency.getCurrencyCode());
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
        return rate.stripTrailingZeros().toPlainString();
    }

    /** "+1.2%", with the sign, for something that goes up and down. */
    public String change(BigDecimal percent) {
        return (percent.signum() > 0 ? "+" : "") + percent.toPlainString() + "%";
    }

    /** The amount up to the decimal point, for a balance set in two sizes. */
    public String major(BigDecimal amount, Currency currency) {
        String full = money(amount, currency);
        return isHiding() ? full : full.substring(0, full.lastIndexOf('.'));
    }

    public String major(BigDecimal euros) {
        return major(euros, EURO);
    }

    public String minor(BigDecimal euros) {
        return minor(euros, EURO);
    }

    /** The decimal point and what follows it. */
    public String minor(BigDecimal amount, Currency currency) {
        String full = money(amount, currency);
        return isHiding() ? "" : full.substring(full.lastIndexOf('.'));
    }

    /** "€30.00 goes back to Vault Zero, €5.00 to boris99 and €10.00 to clara_m.", or nothing if it is empty. */
    public String goesBack(SharedPocket shared) {
        return moneyBack(shared, "goes");
    }

    /** The same when it has happened. */
    public String wentBack(SharedPocket shared) {
        return moneyBack(shared, "went");
    }

    private String moneyBack(SharedPocket shared, String verb) {

        Wallet wallet = shared.pocket().getWallet();
        List<String> names = new ArrayList<>();
        List<BigDecimal> amounts = new ArrayList<>();

        if (shared.getOfOwner().signum() > 0) {
            names.add(wallet.getNickname());
            amounts.add(shared.getOfOwner());
        }
        shared.getOwed().forEach(member -> {
            names.add(member.getPerson().getUsername());
            amounts.add(member.getRemaining());
        });

        StringBuilder sentence = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                sentence.append(i == names.size() - 1 ? " and " : ", ");
            }
            sentence.append(money(amounts.get(i), wallet.getCurrency()))
                    .append(i == 0 ? " %s back to ".formatted(verb) : " to ")
                    .append(names.get(i));
        }
        return names.isEmpty() ? "" : sentence.append('.').toString();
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
        return words.charAt(0) + words.substring(1).toLowerCase(Locale.ROOT);
    }

    public String day(LocalDateTime moment) {
        return day(moment.toLocalDate(), LocalDate.now());
    }

    public String day(LocalDate day, LocalDate today) {
        if (day.equals(today)) {
            return "Today";
        }
        if (day.equals(today.minusDays(1))) {
            return "Yesterday";
        }
        return day.format(day.getYear() == today.getYear() ? DAY_THIS_YEAR : DAY);
    }

    public String date(LocalDateTime moment) {
        return moment.format(DATE);
    }

    public String date(LocalDate day) {
        return day.format(DATE);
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
        return day.format(DAY_AND_MONTH);
    }

    /** "December 2026" */
    public String month(YearMonth month) {
        return month.format(MONTH);
    }

    /** "1 to 26 December 2026", for two days of the same month. */
    public String period(LocalDate from, LocalDate to) {
        return (from.equals(to) ? "" : from.getDayOfMonth() + " to ") + to.format(DAY);
    }

    public String time(LocalDateTime moment) {
        return moment.format(TIME);
    }

    /** "today at 18:36", in the middle of a sentence. */
    public String moment(LocalDateTime moment) {
        LocalDate today = LocalDate.now();
        LocalDate day = moment.toLocalDate();
        boolean recent = !day.isBefore(today.minusDays(1));

        return (recent ? day(day, today).toLowerCase(Locale.ENGLISH) : date(day)) + " at " + time(moment);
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
