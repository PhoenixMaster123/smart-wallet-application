package app.web.view;

import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.repository.UserRepository;
import app.web.mapper.DtoMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** The people somebody exchanged money with lately, and what it was. Their names need not be typed then. */
@Component
public class RecentPeople {

    private static final int SUGGESTED = 5;

    private static final int TRANSFERS_SHOWN = 5;

    /** How many of the latest movements are searched for them. */
    private static final int MOVEMENTS_SEARCHED = 100;

    private final TransactionService transactionService;
    private final UserRepository userRepository;

    @Autowired
    public RecentPeople(TransactionService transactionService, UserRepository userRepository) {
        this.transactionService = transactionService;
        this.userRepository = userRepository;
    }

    /** Those who got money from the user. */
    public List<String> paidBy(User user) {
        return find(user, movement -> !movement.isIncoming());
    }

    /** Those who got money from the user or sent them some. */
    public List<String> around(User user) {
        return find(user, movement -> true);
    }

    /** The latest transfers in both directions, also those that failed. */
    public List<Movement> transfersOf(User user) {
        return search(user).limit(TRANSFERS_SHOWN).toList();
    }

    private List<String> find(User user, Predicate<Movement> wanted) {

        List<String> names = search(user)
                .filter(movement -> !movement.isFailed())
                .filter(wanted)
                .map(Movement::getTitle)
                .distinct()
                .toList();
        List<String> closed = names.isEmpty() ? List.of() : userRepository.findClosed(names);

        return names.stream().filter(name -> !closed.contains(name)).limit(SUGGESTED).toList();
    }

    private Stream<Movement> search(User user) {
        return transactionService.getLatestByUserId(user.getId(), MOVEMENTS_SEARCHED).stream()
                // With whom somebody else had to do in a shared wallet does not matter
                .filter(transaction -> transaction.getMadeBy() == null)
                .map(transaction -> DtoMapper.toMovement(transaction, user.getUsername()))
                .filter(Movement::isPerson);
    }
}
