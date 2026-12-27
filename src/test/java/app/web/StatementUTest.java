package app.web;

import app.transaction.model.TransactionCategory;
import app.web.view.Movement;
import app.web.view.Statement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class StatementUTest {

    private static final UUID ID = UUID.fromString("0642dd9b-bd24-48c6-b874-87d02be410ec");

    private static Movement.MovementBuilder row() {
        return Movement.builder()
                .id(ID).title("ivan123").action("Sent").walletId("w1")
                .amount(new BigDecimal("1012.7")).balanceLeft(new BigDecimal("7.25"))
                .currency(Currency.getInstance("EUR"))
                .category(TransactionCategory.BILLS)
                .createdOn(LocalDateTime.of(2026, 12, 4, 8, 5));
    }

    private static List<String> lines(Movement... rows) {
        return Statement.of(List.of(rows), Map.of("w1", "Vault Zero")).lines().toList();
    }

    @Test
    @DisplayName("Money out is negative, amounts have two decimals and no thousands separator")
    void whenMoneyWasSent_thenTheLineHasEverythingAboutIt() {
        List<String> lines = lines(row().note("Pizza night").build());

        assertThat(lines).containsExactly(
                "Date,Time,Name,Type,Note,Amount,Currency,Status,Reason,Balance after,Wallet,Transaction ID,Category,By",
                "2026-12-04,08:05,\"ivan123\",\"Sent\",\"Pizza night\",-1012.70,EUR,Completed,\"\",7.25,\"Vault Zero\"," + ID
                        + ",\"Bills\",\"\"");
    }

    @Test
    void whenSomebodyElseHasMadeThePayment_thenTheLineSaysWho() {
        assertThat(lines(row().madeBy("maria_k").build()).get(1)).endsWith(",\"Bills\",\"maria_k\"");
    }

    @Test
    void whenMoneyCameInOrFailed_thenSignAndStatusSaySo() {
        List<String> lines = lines(
                row().incoming(true).action("Received").build(),
                row().failed(true).failureReason("Not enough funds").build());

        assertThat(lines.get(1)).contains(",1012.70,EUR,Completed,");
        assertThat(lines.get(2)).contains(",-1012.70,EUR,Failed,\"Not enough funds\",");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\t=1+1", "\r=1+1", "\n=1+1", "  =1+1", "\uFF1D1+1",
            "x;=1+1;", "x\t=1+1\t", "x\n=1+1", "x\r\n=1+1", "x\u2028=1+1", "x\u0085=1+1", "x\";=1+1;\"", ";=1+1", "x,=1+1,"})
    @DisplayName("No cell is calculated, whichever separator the spreadsheet of a country expects")
    void whenTextLooksLikeAFormula_thenItCannotRun(String text) {
        String statement = Statement.of(
                List.of(row().title(text).note(text).build()), Map.of("w1", text));

        for (char separator : new char[]{',', ';', '\t'}) {
            assertThat(cells(statement, separator))
                    .filteredOn(cell -> !cell.matches("-?[0-9.]+"))
                    .noneMatch(cell -> "=+-@\uFF1D\uFF0B\uFF0D\uFF20".contains(cell.strip().substring(0, 1)));
        }
    }

    @Test
    @DisplayName("Quotes, separators and line breaks stay inside their cell")
    void whenTextHasSeparators_thenItDoesNotStartANewCell() {
        String statement = Statement.of(
                List.of(row().note("a \"big\" one, really; yes\nor no").build()), Map.of("w1", "Vault Zero"));

        assertThat(cells(statement, ',')).hasSize(26).contains("a \"big\" one, really, yes or no");
    }

    /** Every cell that is not empty, read like a spreadsheet does: quotes count only where a cell begins. */
    private static List<String> cells(String statement, char separator) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean begins = true;

        for (int i = 0; i < statement.length(); i++) {
            char sign = statement.charAt(i);
            if (quoted && sign == '"' && i + 1 < statement.length() && statement.charAt(i + 1) == '"') {
                cell.append(sign);
                i++;
            } else if (sign == '"' && (quoted || begins)) {
                quoted = !quoted;
                begins = false;
            } else if (!quoted && (sign == separator || "\r\n\u0085\u2028".indexOf(sign) >= 0)) {
                cells.add(cell.toString());
                cell.setLength(0);
                begins = true;
            } else {
                cell.append(sign);
                begins = false;
            }
        }

        return cells.stream().filter(found -> !found.isBlank()).toList();
    }
}
