package app.web;

import app.web.view.Movement;
import app.web.view.Statement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
                "Date,Time,Name,Type,Note,Amount,Currency,Status,Reason,Balance after,Wallet,Transaction ID",
                "2026-12-04,08:05,\"ivan123\",\"Sent\",\"Pizza night\",-1012.70,EUR,Completed,\"\",7.25,\"Vault Zero\"," + ID);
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
    @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\t=1+1", "\r=1+1", "\n=1+1", "  =1+1", "\uFF1D1+1"})
    @DisplayName("Text that a spreadsheet would calculate is marked as text")
    void whenTextLooksLikeAFormula_thenItCannotRun(String text) {
        String statement = Statement.of(
                List.of(row().title(text).note(text).build()), Map.of("w1", text));

        assertThat(statement).contains(",\"'" + text + "\",\"Sent\",\"'" + text + "\",", ",\"'" + text + "\"," + ID);
    }

    @Test
    @DisplayName("Quotes, separators and line breaks stay inside their cell")
    void whenTextHasSeparators_thenItDoesNotStartANewCell() {
        String statement = Statement.of(
                List.of(row().note("a \"big\" one, really\n=1+1").build()), Map.of());

        assertThat(statement).contains(",\"a \"\"big\"\" one, really\n=1+1\",");
    }
}
