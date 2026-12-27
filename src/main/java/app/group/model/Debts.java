package app.group.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

/**
 * Works out who has to pay whom so that everybody is even, with as few payments as possible.
 * <p>
 * If some people are even among themselves, they need not pay the others. Such a part of n people takes n - 1 payments,
 * so the fewest are left if there are as many parts as possible.
 */
public final class Debts {

    private static final int CENTS = 2;

    /** What somebody has to pay somebody else. */
    public record Debt<P>(P from, P to, BigDecimal amount) {
    }

    private Debts() {
    }

    /**
     * The same balances always give the same payments, so nobody sees others than the rest.
     *
     * @param balances what everybody gets back, or owes if it is negative. Of two who owe the same, the first one pays
     *                 first. All of them together are nothing, because everybody owes what somebody else gets
     */
    public static <P> List<Debt<P>> of(Map<P, BigDecimal> balances) {

        List<P> people = balances.keySet().stream().filter(person -> balances.get(person).signum() != 0).toList();
        long[] cents = people.stream()
                .mapToLong(person -> balances.get(person).movePointRight(CENTS).longValueExact()).toArray();

        if (LongStream.of(cents).sum() != 0) {
            throw new IllegalArgumentException("These balances do not add up: " + balances.values());
        }

        List<Debt<P>> debts = new ArrayList<>();
        for (int part : partsOf(cents)) {
            settle(part, people, cents, debts);
        }
        return debts;
    }

    /** As many parts as possible that are even in themselves. The bits of each number say who is in it. */
    private static List<Integer> partsOf(long[] cents) {

        int everybody = (1 << cents.length) - 1;
        long[] sums = new long[everybody + 1];
        // Into how many even parts each set of people falls at most. Whoever is left over does not count
        int[] parts = new int[everybody + 1];

        for (int set = 1; set <= everybody; set++) {
            int first = Integer.numberOfTrailingZeros(set);
            sums[set] = sums[set ^ 1 << first] + cents[first];

            for (int person = first; person < cents.length; person++) {
                if (isIn(set, person)) {
                    parts[set] = Math.max(parts[set], parts[set ^ 1 << person]);
                }
            }
            if (sums[set] == 0) {
                parts[set]++;
            }
        }

        List<Integer> found = new ArrayList<>();
        int rest = everybody;
        while (rest != 0) {
            int before = rest;
            do {
                rest ^= 1 << leastMissed(rest, sums, parts);
            } while (sums[rest] != 0);
            found.add(before ^ rest);
        }
        return found;
    }

    /** The first one of the set without whom the rest still falls into as many parts as it can. */
    private static int leastMissed(int set, long[] sums, int[] parts) {

        int wanted = sums[set] == 0 ? parts[set] - 1 : parts[set];
        int person = Integer.numberOfTrailingZeros(set);

        while (!isIn(set, person) || parts[set ^ 1 << person] != wanted) {
            person++;
        }
        return person;
    }

    private static boolean isIn(int set, int person) {
        return (set >> person & 1) == 1;
    }

    /** Whoever owes the most pays the one who gets the most. That makes one of them even every time. */
    private static <P> void settle(int part, List<P> people, long[] cents, List<Debt<P>> debts) {

        int from = Integer.numberOfTrailingZeros(part);
        int to = from;
        for (int person = from; person < cents.length; person++) {
            if (isIn(part, person)) {
                from = cents[person] < cents[from] ? person : from;
                to = cents[person] > cents[to] ? person : to;
            }
        }
        if (from == to) {
            return;
        }

        long amount = Math.min(-cents[from], cents[to]);
        cents[from] += amount;
        cents[to] -= amount;
        debts.add(new Debt<>(people.get(from), people.get(to), BigDecimal.valueOf(amount, CENTS)));

        settle(part, people, cents, debts);
    }
}
