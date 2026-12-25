package app.web.view;

import app.transaction.service.TransactionService;
import app.user.model.User;
import app.web.mapper.DtoMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Predicate;

/** The people somebody exchanged money with lately, so their names need not be typed. */
@Component
public class RecentPeople {

    private static final int SUGGESTED = 5;

    /** How many of the latest movements are searched for them. */
    private static final int MOVEMENTS_SEARCHED = 100;

    private final TransactionService transactionService;

    @Autowired
    public RecentPeople(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    /** Those who got money from the user. */
    public List<String> paidBy(User user) {
        return find(user, movement -> !movement.isIncoming());
    }

    /** Those who got money from the user or sent them some. */
    public List<String> around(User user) {
        return find(user, movement -> true);
    }

    private List<String> find(User user, Predicate<Movement> wanted) {
        return transactionService.getLatestByUserId(user.getId(), MOVEMENTS_SEARCHED).stream()
                .map(transaction -> DtoMapper.toMovement(transaction, user.getUsername()))
                .filter(movement -> movement.isPerson() && !movement.isFailed())
                .filter(wanted)
                .map(Movement::getTitle)
                .distinct()
                .limit(SUGGESTED)
                .toList();
    }
}
