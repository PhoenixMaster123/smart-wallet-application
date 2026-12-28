package app.web.view;

import app.language.Texts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A list of movements as CSV, for a spreadsheet. */
public final class Statement {


    /** What a formula begins with, also in the wide letters of East Asian keyboards. */
    private static final String FORMULA_STARTS = "=+-@\uFF1D\uFF0B\uFF0D\uFF20";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private Statement() {
    }

    /** @param walletNames by the id of the wallet */
    public static String of(List<Movement> rows, Map<String, String> walletNames) {
        return rows.stream()
                .map(row -> line(row, walletNames.get(row.getWalletId())))
                .collect(Collectors.joining("\r\n", header() + "\r\n", "\r\n"));
    }

    private static String header() {
        return String.join(",",
                Texts.of("Date"), Texts.of("Time"), Texts.of("Name"), Texts.of("Type"), Texts.of("Note"),
                Texts.of("Amount"), Texts.of("Currency"), Texts.of("Status"), Texts.of("Reason"),
                Texts.of("Balance after"), Texts.of("Wallet"), Texts.of("Transaction ID"), Texts.of("Category"),
                Texts.of("payment|By"));
    }

    private static String line(Movement row, String wallet) {
        return Stream.of(
                row.getCreatedOn().toLocalDate(),
                row.getCreatedOn().format(TIME),
                text(row.getTitle()),
                text(row.getAction()),
                text(row.getNote()),
                number(row.isIncoming() ? row.getAmount() : row.getAmount().negate()),
                row.getCurrency().getCurrencyCode(),
                Texts.of(row.isFailed() ? "Failed" : "Completed"),
                text(row.getFailureReason()),
                number(row.getBalanceLeft()),
                text(wallet),
                row.getId(),
                text(Texts.of(row.getCategory().getLabel())),
                text(row.getMadeBy())
        ).map(Object::toString).collect(Collectors.joining(","));
    }

    private static String number(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Names and notes are typed by other people. A cell that begins like a formula
     * would be calculated on opening the file, so an apostrophe goes before it.
     * Spreadsheets in many countries split at semicolons and then take no notice of
     * the quotes, so nothing in the text may start another cell or line either.
     */
    private static String text(String value) {
        if (value == null) {
            return "\"\"";
        }
        String cell = value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]+", " ").replace(';', ',').strip();
        boolean formula = !cell.isEmpty() && FORMULA_STARTS.indexOf(cell.charAt(0)) >= 0;

        return "\"" + (formula ? "'" : "") + cell.replace("\"", "\"\"") + "\"";
    }
}
