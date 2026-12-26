package app.report.repository;

import app.report.model.DayTotal;
import app.report.model.Held;
import app.report.model.People;
import app.report.model.PlanCount;
import app.transaction.model.Transaction;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Totals over everybody. The database adds them up, so that no page has to load every transaction. */
public interface ReportRepository extends Repository<Transaction, UUID> {

    /** @param since who has registered since then is new */
    @Query("""
            select new app.report.model.People(
                count(person),
                count(case when person.active = true then 1 end),
                count(case when person.role = app.user.model.UserRole.ADMIN then 1 end),
                count(case when person.createdOn >= :since then 1 end))
            from User person""")
    People countPeople(LocalDateTime since);

    @Query("""
            select new app.report.model.Held(wallet.currency, count(wallet), sum(wallet.balance))
            from Wallet wallet
            group by wallet.currency""")
    List<Held> sumWallets();

    @Query("""
            select new app.report.model.Held(pocket.wallet.currency, count(pocket), sum(pocket.balance))
            from Pocket pocket
            group by pocket.wallet.currency""")
    List<Held> sumPockets();

    @Query("""
            select new app.report.model.DayTotal(
                cast(transaction.createdOn as LocalDate), transaction.type, transaction.status, transaction.category,
                case when transaction.category is null then transaction.description else '' end,
                transaction.failureReason, transaction.currency, count(transaction),
                coalesce(sum(transaction.euros), 0),
                coalesce(sum(case when transaction.euros is null then transaction.amount end), 0))
            from Transaction transaction
            where transaction.createdOn >= :since
            group by
                cast(transaction.createdOn as LocalDate), transaction.type, transaction.status, transaction.category,
                case when transaction.category is null then transaction.description else '' end,
                transaction.failureReason, transaction.currency""")
    List<DayTotal> sumTransactions(LocalDateTime since);

    @Query("""
            select new app.report.model.PlanCount(subscription.type, count(subscription))
            from Subscription subscription
            where subscription.status = app.subscription.model.SubscriptionStatus.ACTIVE
            group by subscription.type""")
    List<PlanCount> countPlans();

    @Query("""
            select coalesce(sum(subscription.price), 0)
            from Subscription subscription
            where subscription.createdOn >= :since""")
    BigDecimal sumPlanPrices(LocalDateTime since);
}
