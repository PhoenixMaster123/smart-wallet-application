package app.report.model;

import app.analytics.model.AmountShare;
import app.analytics.model.WeeklyChart;
import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;

/**
 * The whole platform at a glance, in euros. What is said about payments, new people and paid
 * plans is about the last days, everything else about this moment.
 *
 * @param held         what all wallets and pockets are worth together
 * @param currencies   what is in them, the currency that is worth the most first
 * @param chart        what came in from outside and what went out again
 * @param payments     how often people paid each other, a shop or for a plan, or tried to
 * @param paid         how much they paid
 * @param failed       how many of the payments did not work
 * @param failedShare  which part of them that is, 0 to 1
 * @param reasons      why, the most frequent ones first
 * @param plans        how many people are on each of them
 * @param paidForPlans what they paid for that
 */
@Builder
public record PlatformReport(
        People people,
        BigDecimal held, long wallets, long pockets, List<CurrencyShare> currencies,
        WeeklyChart chart,
        long payments, BigDecimal paid, List<AmountShare> categories,
        long failed, double failedShare, List<CountShare> reasons,
        List<CountShare> plans, BigDecimal paidForPlans) {
}
