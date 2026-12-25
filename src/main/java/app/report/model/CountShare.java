package app.report.model;

/**
 * How many there are of one kind.
 *
 * @param share the part of all of them, 0 to 1
 */
public record CountShare(String name, long count, double share) {

    public static CountShare of(String name, long count, long all) {
        return new CountShare(name, count, partOf(count, all));
    }

    public static double partOf(long count, long all) {
        return all == 0 ? 0 : (double) count / all;
    }
}
