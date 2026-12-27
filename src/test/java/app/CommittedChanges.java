package app;

import app.user.model.Country;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.repository.WalletRepository;
import app.wallet.service.WalletService;
import app.web.dto.RegisterRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * For tests of what happens between transactions. Not transactional like the
 * others, because every change has to commit on its own, so they clean up
 * after themselves.
 */
@SpringBootTest
@ActiveProfiles("test")
@Timeout(60)
public abstract class CommittedChanges {

    /** What points to the things of somebody else has to go first. */
    private static final List<List<String>> TABLES = List.of(
            List.of("payment_request.requester_id", "scheduled_transfer.owner_id", "notification.owner_id",
                    "exchange_order.owner_id", "recurring_payment.owner_id", "blocked_shop.owner_id",
                    "pocket_member.person_id", "card.owner_id"),
            List.of("transaction.owner_id", "budget.owner_id", "pocket.owner_id",
                    "subscription.owner_id", "wallet.owner_id", "rate_alert.owner_id", "known_browser.owner_id",
                    "category_rule.owner_id"));

    /** Nobody owns a group, and no other test uses one at the same time. */
    private static final List<String> GROUP_TABLES =
            List.of("settlement_request", "bill_share", "group_bill", "group_member", "bill_group");

    @Autowired
    protected UserService userService;

    @Autowired
    protected WalletService walletService;

    @Autowired
    protected WalletRepository walletRepository;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    /** What runs the listeners that are asynchronous. */
    @Autowired
    protected ThreadPoolTaskExecutor taskExecutor;

    private final List<User> users = new ArrayList<>();

    /** Notifications are written after the payment, by threads that nobody waits for. */
    protected void waitForNotifications() {
        ThreadPoolExecutor threads = taskExecutor.getThreadPoolExecutor();
        await().pollInterval(Duration.ofMillis(5)).during(Duration.ofMillis(30))
                .until(() -> threads.getQueue().isEmpty() && threads.getActiveCount() == 0);
    }

    @AfterEach
    void cleanUp() {
        waitForNotifications();
        GROUP_TABLES.forEach(table -> jdbcTemplate.update("delete from " + table));
        for (List<String> tables : TABLES) {
            for (User user : users) {
                tables.forEach(column -> deleteRowsOf(user, column));
            }
        }
        jdbcTemplate.update("delete from wallet where owner_id is null");
        users.forEach(user -> jdbcTemplate.update("delete from users where username = ?", user.getUsername()));
        users.clear();
    }

    /** @param column the table and its column that says whose row it is */
    private void deleteRowsOf(User user, String column) {
        String[] names = column.split("\\.");
        jdbcTemplate.update("delete from %s where %s in (select id from users where username = ?)"
                .formatted(names[0], names[1]), user.getUsername());
    }

    /** Somebody with €20.00. */
    protected User register(String username) {
        User user = userService.register(RegisterRequest.builder()
                .username(username).password("123123").country(Country.BULGARIA).build());
        users.add(user);
        return user;
    }

    protected static UUID walletOf(User user) {
        return user.getWallets().get(0).getId();
    }

    protected BigDecimal balanceOf(User user) {
        return walletRepository.findByOwnerUsername(user.getUsername()).stream()
                .map(Wallet::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Null where the request was turned down. */
    protected static <T> Callable<T> orNull(Callable<T> request) {
        return () -> {
            try {
                return request.call();
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /** Starts all of them at once and waits for their results. */
    protected <T> List<T> atOnce(List<Callable<T>> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<T>> running = new ArrayList<>();
            for (Callable<T> request : requests) {
                running.add(threads.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> result : running) {
                results.add(result.get());
            }
            return results;
        } finally {
            threads.shutdown();
            assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }
}
