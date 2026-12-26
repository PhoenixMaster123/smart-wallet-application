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
import java.util.HashMap;
import java.util.Map;

/**
 * The reference rates of one day.
 *
 * @param perEuro what one euro buys, by code, as there may be currencies that Java does not know
 */
public record DailyRates(LocalDate date, Map<String, BigDecimal> perEuro) {

    private static final String WITHOUT_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";

    /**
     * Reads the file of the European Central Bank. It has a {@code <Cube time='2026-12-24'>}
     * and in it one {@code <Cube currency='USD' rate='1.0695'/>} for each currency.
     */
    public static DailyRates read(byte[] file) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // So that the file cannot make the parser open others
            factory.setFeature(WITHOUT_DOCTYPE, true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // Throws errors like the default one, but does not print them
            builder.setErrorHandler(new DefaultHandler());

            return of(builder.parse(new ByteArrayInputStream(file)).getElementsByTagName("Cube"));
        } catch (ParserConfigurationException | SAXException | IOException | DateTimeException e) {
            throw new IllegalArgumentException("This is not a file with exchange rates", e);
        }
    }

    private static DailyRates of(NodeList cubes) {

        LocalDate date = null;
        Map<String, BigDecimal> perEuro = new HashMap<>();

        for (int i = 0; i < cubes.getLength(); i++) {
            Element cube = (Element) cubes.item(i);
            if (cube.hasAttribute("time")) {
                date = LocalDate.parse(cube.getAttribute("time"));
            }
            if (cube.hasAttribute("currency")) {
                perEuro.put(cube.getAttribute("currency"), new BigDecimal(cube.getAttribute("rate")));
            }
        }

        if (date == null) {
            throw new IllegalArgumentException("The file does not say from which day the exchange rates are");
        }
        return new DailyRates(date, perEuro);
    }
}
