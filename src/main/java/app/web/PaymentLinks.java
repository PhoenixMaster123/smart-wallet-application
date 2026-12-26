package app.web;

import app.exchange.service.ExchangeRates;
import app.transaction.model.Purpose;
import app.web.dto.PaymentLink;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.Map;

/** Reads and writes the links with which people get paid. */
@Component
public class PaymentLinks {

    /** Where they lead. */
    public static final String PAGE = "/pay";

    private final ExchangeRates exchangeRates;

    @Autowired
    public PaymentLinks(ExchangeRates exchangeRates) {
        this.exchangeRates = exchangeRates;
    }

    /**
     * Leaves out what makes no sense. Anybody can write a link, and whoever opens it cannot
     * correct it. An amount needs a currency.
     */
    public PaymentLink clean(PaymentLink link, BindingResult problems) {

        boolean asksForAmount = link.getAsked() != null && !problems.hasFieldErrors("asked")
                && link.getCurrency() != null && exchangeRates.getCurrencies().contains(link.getCurrency());

        return PaymentLink.builder()
                .to(link.getTo())
                .asked(asksForAmount ? link.getAsked() : null)
                .currency(asksForAmount ? link.getCurrency() : null)
                .note(problems.hasFieldErrors("note") ? null : Purpose.noteOf(link.getNote()))
                .build();
    }

    /** The whole address, for others. */
    public String addressOf(PaymentLink link) {

        UriComponentsBuilder address = ServletUriComponentsBuilder.fromCurrentContextPath().path(PAGE);
        Map<String, Object> values = new HashMap<>();

        add(address, values, "to", link.getTo());
        if (link.getAsked() != null) {
            add(address, values, "asked", link.getAsked().setScale(2));
            add(address, values, "currency", link.getCurrency());
        }
        if (link.getNote() != null) {
            add(address, values, "note", link.getNote());
        }

        String text = address.encode().buildAndExpand(values).toUriString();

        // Messengers take a dot at the end for the one of the sentence
        return text.endsWith(".") ? text.substring(0, text.length() - 1) + "%2E" : text;
    }

    private static void add(UriComponentsBuilder address, Map<String, Object> values, String name, Object value) {
        address.queryParam(name, "{" + name + "}");
        values.put(name, value);
    }
}
