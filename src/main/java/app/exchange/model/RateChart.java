package app.exchange.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.stream.Collectors;

/**
 * How a rate has moved, the oldest day first.
 *
 * @param days at least two. The last one has the rate that applies now.
 */
public record RateChart(List<Day> days) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** @param rates of at least two days */
    public static RateChart of(SortedMap<LocalDate, BigDecimal> rates) {

        double lowest = Collections.min(rates.values()).doubleValue();
        double range = Collections.max(rates.values()).doubleValue() - lowest;
        List<Day> days = new ArrayList<>();

        for (Map.Entry<LocalDate, BigDecimal> day : rates.entrySet()) {
            // A rate that never changes is a line in the middle
            double height = range == 0 ? 0.5 : (day.getValue().doubleValue() - lowest) / range;
            days.add(new Day(day.getKey(), day.getValue(),
                    rounded(100.0 * days.size() / (rates.size() - 1)), rounded(100 - 100 * height)));
        }

        return new RateChart(List.copyOf(days));
    }

    /** More than two decimals nobody can see. */
    private static double rounded(double place) {
        return Math.round(place * 100) / 100.0;
    }

    public Day getNow() {
        return days.get(days.size() - 1);
    }

    /** The latest one, if there are several. */
    public Day getLowest() {
        return latest(Comparator.comparing(Day::rate).reversed());
    }

    /** The latest one, if there are several. */
    public Day getHighest() {
        return latest(Comparator.comparing(Day::rate));
    }

    private Day latest(Comparator<Day> order) {
        return Collections.max(days, order.thenComparing(Day::date));
    }

    /** From the first day to the last one, in percent. */
    public BigDecimal getChange() {
        BigDecimal first = days.get(0).rate();

        return getNow().rate().subtract(first).multiply(HUNDRED).divide(first, 1, RoundingMode.HALF_UP);
    }

    /** How many days there are before the last one. */
    public int getEarlier() {
        return days.size() - 1;
    }

    /** On how many of them one got less than now. */
    public long getWorse() {
        return days.stream().filter(day -> day.rate().compareTo(getNow().rate()) < 0).count();
    }

    /** What an SVG path needs to draw it, in a space of 100 by 100. */
    public String getPath() {
        return days.stream().map(day -> day.x() + " " + day.y()).collect(Collectors.joining(" L", "M", ""));
    }

    /**
     * What one unit of a currency bought of the other one on a day.
     *
     * @param x where it is in the chart, from 0 on the left to 100 on the right
     * @param y from 0 at the top to 100 at the bottom
     */
    public record Day(LocalDate date, BigDecimal rate, double x, double y) {
    }
}
