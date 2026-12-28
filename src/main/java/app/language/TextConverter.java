package app.language;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.stream.StreamSupport;

/**
 * Keeps a {@link Text} in one column of the database, as JSON:
 * {@code {"text": "%s sent you %s", "values": ["boris99", {"amount": "5.00", "currency": "EUR"}]}}.
 */
@Converter
public class TextConverter implements AttributeConverter<Text, String> {

    /** For the column. Whatever people type is shorter by far, see the test of this class. */
    public static final int LONGEST = 2000;

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final ObjectMapper READER = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(Text text) {
        return text == null ? null : write(text).toString();
    }

    private static JsonNode write(Object value) {
        if (value instanceof Text text) {
            ObjectNode node = JSON.objectNode().put("text", text.pattern());
            text.values().forEach(inside -> node.withArray("values").add(write(inside)));

            return node;
        }
        if (value instanceof Money money) {
            return JSON.objectNode().put("amount", money.amount().toPlainString())
                    .put("currency", money.currency().getCurrencyCode());
        }
        if (value instanceof LocalDate day) {
            return JSON.objectNode().put("day", day.toString());
        }
        if (value instanceof BigDecimal rate) {
            return JSON.objectNode().put("rate", rate.toPlainString());
        }
        return value instanceof Number number ? JSON.numberNode(number.intValue()) : JSON.textNode(value.toString());
    }

    @Override
    public Text convertToEntityAttribute(String json) {
        try {
            return json == null ? null : (Text) read(READER.readTree(json));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("This is no text: " + json, e);
        }
    }

    private static Object read(JsonNode node) {
        if (node.isInt()) {
            return node.intValue();
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.has("amount")) {
            return new Money(new BigDecimal(node.get("amount").textValue()),
                    Currency.getInstance(node.get("currency").textValue()));
        }
        if (node.has("day")) {
            return LocalDate.parse(node.get("day").textValue());
        }
        if (node.has("rate")) {
            return new BigDecimal(node.get("rate").textValue());
        }
        List<Object> values = StreamSupport.stream(node.path("values").spliterator(), false)
                .map(TextConverter::read).toList();

        return new Text(node.get("text").textValue(), values);
    }
}
