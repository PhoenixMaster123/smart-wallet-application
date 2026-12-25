package app.request.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

/**
 * A bill divided between several people, in whole cents that add up to exactly
 * the total.
 *
 * @param own    what the one who divides it pays, or null if they do not take part
 * @param shares what everybody else pays
 */
public record Split(BigDecimal own, List<Share> shares) {

    private static final int CENTS = 2;

    public record Share(String person, BigDecimal amount) {
    }

    /** Cents that are left over are spread from the front, starting with the one who divides the bill. */
    public static Split of(BigDecimal total, List<String> people, boolean sharing) {
        int first = sharing ? 1 : 0;
        int parts = people.size() + first;
        long cents = total.movePointRight(CENTS).longValueExact();

        List<BigDecimal> amounts = IntStream.range(0, parts)
                .mapToObj(part -> BigDecimal.valueOf(cents / parts + (part < cents % parts ? 1 : 0), CENTS))
                .toList();

        return new Split(sharing ? amounts.get(0) : null, IntStream.range(0, people.size())
                .mapToObj(i -> new Share(people.get(i), amounts.get(first + i)))
                .toList());
    }

    /** What the others pay together. */
    public BigDecimal getRequested() {
        return shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
