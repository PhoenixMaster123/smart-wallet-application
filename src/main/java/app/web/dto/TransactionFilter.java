package app.web.dto;

import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionPeriod;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Which transactions somebody wants to see. What is null does not limit them. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransactionFilter {

    /** Part of a name or a note, or an amount. */
    private String q;

    private UUID wallet;

    private TransactionType type;

    private TransactionStatus status;

    private TransactionPeriod period;

    private TransactionCategory category;

    public boolean isActive() {
        return !toQuery().isEmpty();
    }

    /** What is chosen besides the text, for the search form to send along. */
    public Map<String, Object> getChoices() {
        Map<String, Object> choices = new LinkedHashMap<>();
        choices.put("wallet", wallet);
        choices.put("type", type);
        choices.put("status", status);
        choices.put("period", period);
        choices.put("category", category);
        choices.values().removeIf(value -> value == null);
        return choices;
    }

    /** The filter as the end of an address, "?q=ivan&type=DEPOSIT". */
    public String toQuery() {
        return with("q", q == null || q.isBlank() ? null : q.strip());
    }

    /** The same with one part changed, or left out if the value is null. */
    public String with(String part, Object value) {
        Map<String, Object> parts = new LinkedHashMap<>();
        parts.put("q", q == null || q.isBlank() ? null : q.strip());
        parts.put("wallet", wallet);
        parts.put("type", type);
        parts.put("status", status);
        parts.put("period", period);
        parts.put("category", category);
        parts.put(part, value);

        String query = parts.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .map(entry -> entry.getKey() + "="
                        + UriUtils.encode(entry.getValue().toString(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));

        return query.isEmpty() ? "" : "?" + query;
    }
}
