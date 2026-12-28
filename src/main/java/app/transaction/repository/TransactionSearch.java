package app.transaction.repository;

import app.language.Texts;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.web.dto.TransactionFilter;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Turns a filter into a query. The owner is always part of it. */
public final class TransactionSearch {

    private static final Pattern AMOUNT = Pattern.compile("\\d{1,12}([.,]\\d{1,2})?");

    private static final char ESCAPE = '!';

    private TransactionSearch() {
    }

    public static Specification<Transaction> of(UUID ownerId, TransactionFilter filter, LocalDate today) {
        return (transaction, query, builder) -> {
            List<Predicate> rules = new ArrayList<>();
            rules.add(builder.equal(transaction.get("owner").get("id"), ownerId));

            if (filter.getWallet() != null) {
                String wallet = filter.getWallet().toString();
                rules.add(builder.or(
                        builder.equal(transaction.get("sender"), wallet),
                        builder.equal(transaction.get("receiver"), wallet)));
            }
            if (filter.getType() != null) {
                rules.add(builder.equal(transaction.get("type"), filter.getType()));
            }
            if (filter.getStatus() != null) {
                rules.add(builder.equal(transaction.get("status"), filter.getStatus()));
            }
            if (filter.getPeriod() != null) {
                rules.add(builder.greaterThanOrEqualTo(
                        transaction.get("createdOn"), filter.getPeriod().from(today).atStartOfDay()));
                rules.add(builder.lessThan(
                        transaction.get("createdOn"), filter.getPeriod().until(today).atStartOfDay()));
            }
            if (filter.getCategory() != null) {
                rules.add(countsFor(filter.getCategory(), transaction, builder));
            }
            if (filter.getQ() != null && !filter.getQ().isBlank()) {
                rules.add(mentions(filter.getQ().strip(), transaction, builder));
            }
            return builder.and(rules.toArray(Predicate[]::new));
        };
    }

    /** Looks for the text where a row in the feed shows it: in names, notes and amounts. */
    private static Predicate mentions(String text, Root<Transaction> transaction, CriteriaBuilder builder) {
        Path<String> description = transaction.get("description");
        String pattern = "%" + text.toLowerCase(Locale.ROOT).replaceAll("([!%_])", ESCAPE + "$1") + "%";

        List<Predicate> places = new ArrayList<>();
        places.add(builder.like(builder.lower(transaction.get("counterparty")), pattern, ESCAPE));
        places.add(builder.like(builder.lower(transaction.get("note")), pattern, ESCAPE));
        places.add(builder.like(builder.lower(transaction.get("madeBy")), pattern, ESCAPE));
        // The description of a transfer also has the searcher's own name in it,
        // so it only counts where it is the only place the other name could be.
        places.add(builder.and(
                builder.isNull(transaction.get("counterparty")),
                builder.like(builder.lower(description), pattern, ESCAPE)));

        // Some rows are called something else than what is stored
        Path<TransactionCategory> chosen = transaction.get("chosenCategory");
        for (TransactionCategory category : TransactionCategory.values()) {
            if (contains(Texts.of(category.getLabel()), text)) {
                places.add(builder.equal(chosen, category));
            }
            if (category.getWording() != null && contains(Texts.of(category.getWording()), text)) {
                Predicate kind = isA(category, transaction, builder);
                // What was bought is called by what it counts for. A plan is always called one.
                places.add(category == TransactionCategory.SUBSCRIPTION
                        ? kind : builder.and(builder.isNull(chosen), kind));
            }
        }
        for (SubscriptionType plan : SubscriptionType.values()) {
            if (contains(Texts.of("%s plan", plan.getDisplayName()), text)) {
                places.add(builder.and(
                        isA(TransactionCategory.SUBSCRIPTION, transaction, builder),
                        builder.like(description, "% " + plan.name())));
            }
        }

        if (AMOUNT.matcher(text).matches()) {
            BigDecimal amount = new BigDecimal(text.replace(',', '.'));
            // "12" finds 12.75 as well, "12.75" only itself
            places.add(amount.scale() > 0
                    ? builder.equal(transaction.get("amount"), amount)
                    : builder.and(
                            builder.greaterThanOrEqualTo(transaction.get("amount"), amount),
                            builder.lessThan(transaction.get("amount"), amount.add(BigDecimal.ONE))));
        }
        return builder.or(places.toArray(Predicate[]::new));
    }

    /** {@link TransactionCategory#countedFor} as a query. */
    private static Predicate countsFor(TransactionCategory category, Root<Transaction> transaction,
                                       CriteriaBuilder builder) {
        Path<TransactionCategory> chosen = transaction.get("chosenCategory");

        return builder.or(builder.equal(chosen, category),
                builder.and(builder.isNull(chosen), isA(category, transaction, builder)));
    }

    /** {@link TransactionCategory#of} as a query. */
    private static Predicate isA(TransactionCategory category, Root<Transaction> transaction,
                                 CriteriaBuilder builder) {
        Predicate stored = builder.equal(transaction.get("category"), category);

        if (category == TransactionCategory.OTHER) {
            return builder.or(stored, builder.and(builder.isNull(transaction.get("category")),
                    builder.not(builder.or(Arrays.stream(TransactionCategory.values())
                            .filter(known -> known.getDescriptionStart() != null)
                            .map(known -> begins(known, transaction, builder)).toArray(Predicate[]::new)))));
        }
        return category.getDescriptionStart() == null ? stored
                : builder.or(stored, begins(category, transaction, builder));
    }

    private static Predicate begins(TransactionCategory category, Root<Transaction> transaction,
                                    CriteriaBuilder builder) {
        return builder.like(transaction.get("description"), category.getDescriptionStart() + "%");
    }

    private static boolean contains(String wording, String text) {
        return wording.toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT));
    }
}
