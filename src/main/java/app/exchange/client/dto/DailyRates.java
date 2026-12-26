package app.exchange.client.dto;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The reference rates of one day.
 *
 * @param perEuro what one euro buys, by code, as there may be currencies that Java does not know
 */
public record DailyRates(LocalDate date, Map<String, BigDecimal> perEuro) {

    private static final String WITHOUT_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";

    /** Reads the latest day of a file, see {@link #readAll}. */
    public static DailyRates read(byte[] file) {
        List<DailyRates> days = readAll(file);

        return days.get(days.size() - 1);
    }

    /**
     * Reads a file of the European Central Bank. It has a {@code <Cube time='2026-12-24'>} for each
     * day and in it one {@code <Cube currency='USD' rate='1.0695'/>} for each currency.
     *
     * @return at least one day, the oldest first
     */
    public static List<DailyRates> readAll(byte[] file) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // So that the file cannot make the parser open others
            factory.setFeature(WITHOUT_DOCTYPE, true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // Throws errors like the default one, but does not print them
            builder.setErrorHandler(new DefaultHandler());

            return allOf(cubes(builder.parse(new ByteArrayInputStream(file)).getElementsByTagName("Cube")));
        } catch (ParserConfigurationException | SAXException | IOException | DateTimeException e) {
            throw new IllegalArgumentException("This is not a file with exchange rates", e);
        }
    }

    private static List<DailyRates> allOf(Stream<Element> cubes) {
        List<DailyRates> days = cubes.filter(cube -> cube.hasAttribute("time"))
                .map(DailyRates::of)
                .sorted(Comparator.comparing(DailyRates::date))
                .toList();

        if (days.isEmpty()) {
            throw new IllegalArgumentException("The file does not say from which day the exchange rates are");
        }
        return days;
    }

    private static DailyRates of(Element day) {
        Map<String, BigDecimal> perEuro = new HashMap<>();
        cubes(day.getElementsByTagName("Cube")).forEach(cube ->
                perEuro.put(cube.getAttribute("currency"), new BigDecimal(cube.getAttribute("rate"))));

        return new DailyRates(LocalDate.parse(day.getAttribute("time")), perEuro);
    }

    private static Stream<Element> cubes(NodeList nodes) {
        return IntStream.range(0, nodes.getLength()).mapToObj(nodes::item).map(Element.class::cast);
    }
}
