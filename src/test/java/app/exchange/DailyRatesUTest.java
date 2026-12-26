package app.exchange;

import app.exchange.client.dto.DailyRates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Reading the file with the reference rates of the European Central Bank. */
public class DailyRatesUTest {

    /** The file as the bank publishes it, with fewer currencies. */
    public static String published(LocalDate date, String dollars) {
        return published(Map.of(date, dollars));
    }

    /**
     * The file with several days, of which the bank puts the latest first.
     *
     * @param dollars what one euro buys on each day
     */
    public static String published(Map<LocalDate, String> dollars) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01" \
                xmlns="http://www.ecb.int/vocabulary/2002-08-01/eurofxref">
                \t<gesmes:subject>Reference rates</gesmes:subject>
                \t<gesmes:Sender>
                \t\t<gesmes:name>European Central Bank</gesmes:name>
                \t</gesmes:Sender>
                \t<Cube>%s</Cube>
                </gesmes:Envelope>""".formatted(new TreeMap<>(dollars).descendingMap().entrySet().stream()
                .map(day -> ofDay(day.getKey(), day.getValue())).collect(Collectors.joining()));
    }

    private static String ofDay(LocalDate date, String dollars) {
        return """
                \t\t<Cube time='%s'>
                \t\t\t<Cube currency='USD' rate='%s'/>
                \t\t\t<Cube currency='JPY' rate='173.21'/>
                \t\t\t<Cube currency='GBP' rate='0.83718'/>
                \t\t\t<Cube currency='PLN' rate='4.4243'/>
                \t\t\t<Cube currency='RON' rate='5.3489'/>
                \t\t\t<Cube currency='SEK' rate='11.2380'/>
                \t\t\t<Cube currency='CHF' rate='0.9249'/>
                \t\t</Cube>""".formatted(date, dollars);
    }

    private static DailyRates read(String file) {
        return DailyRates.read(file.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void whenTheFileIsRead_thenItGivesTheDayAndItsRates() {
        DailyRates rates = read(published(LocalDate.of(2026, 12, 24), "1.0695"));

        assertThat(rates.date()).isEqualTo("2026-12-24");
        assertThat(rates.perEuro()).isEqualTo(Map.of(
                "USD", new BigDecimal("1.0695"), "JPY", new BigDecimal("173.21"),
                "GBP", new BigDecimal("0.83718"), "PLN", new BigDecimal("4.4243"),
                "RON", new BigDecimal("5.3489"), "SEK", new BigDecimal("11.2380"),
                "CHF", new BigDecimal("0.9249")));
    }

    @Test
    @DisplayName("The file with the last 90 days gives them from the oldest to the latest")
    void whenTheFileHasSeveralDays_thenTheyAreInOrder() {
        LocalDate day = LocalDate.of(2026, 12, 24);
        byte[] file = published(Map.of(day, "1.0695", day.minusDays(1), "1.0682", day.minusDays(2), "1.0701"))
                .getBytes(StandardCharsets.UTF_8);

        assertThat(DailyRates.readAll(file)).extracting(DailyRates::date, rates -> rates.perEuro().get("USD"))
                .containsExactly(
                        tuple(day.minusDays(2), new BigDecimal("1.0701")),
                        tuple(day.minusDays(1), new BigDecimal("1.0682")),
                        tuple(day, new BigDecimal("1.0695")));
        assertThat(DailyRates.read(file)).isEqualTo(DailyRates.readAll(file).get(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "Service unavailable",
            "<html><body>We are updating our website</body></html>",
            "<Cube><Cube><Cube currency='USD' rate='1.07'/></Cube></Cube>",
            "<Cube><Cube time='tomorrow'><Cube currency='USD' rate='1.07'/></Cube></Cube>",
            "<Cube><Cube time='2026-12-24'><Cube currency='USD' rate='N/A'/></Cube></Cube>",
            "<Cube><Cube time='2026-12-24'><Cube currency='USD' rate='1.07'/>"
    })
    @DisplayName("Anything else than such a file is refused as a whole")
    void whenTheFileIsBroken_thenItIsRefused(String file) {
        assertThatThrownBy(() -> read(file)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("The file cannot make the application open other files")
    void whenTheFileRefersToAnotherOne_thenItIsRefused() throws IOException {
        Path secret = Files.createTempFile("secret", ".txt");
        try {
            Files.writeString(secret, "2026-12-24");
            String file = """
                    <?xml version="1.0"?>
                    <!DOCTYPE Cube [<!ENTITY secret SYSTEM "%s">]>
                    <Cube time='2026-12-24'><Cube currency='USD' rate='1.07'/>&secret;</Cube>""".formatted(secret.toUri());

            assertThatThrownBy(() -> read(file)).isInstanceOf(IllegalArgumentException.class);
        } finally {
            Files.delete(secret);
        }
    }
}
