package app.web.mapper;

import app.analytics.service.AnalyticsService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.user.model.User;
import app.web.dto.EditProfileRequest;
import app.web.view.CurrentUser;
import app.web.view.Movement;
import lombok.experimental.UtilityClass;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@UtilityClass
public class DtoMapper {

    public static EditProfileRequest fromUser(User user) {
        return EditProfileRequest.builder()
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .email(user.getEmail())
                .profilePicture(user.getProfilePicture())
                .build();
    }

    public static CurrentUser toCurrentUser(User user) {
        String fullName = Stream.of(user.getFirstName(), user.getLastName())
                .filter(Objects::nonNull)
                .filter(name -> !name.isBlank())
                .collect(Collectors.joining(" "));

        return CurrentUser.builder()
                .id(user.getId())
                .username(user.getUsername())
                .displayName(fullName.isEmpty() ? user.getUsername() : fullName)
                .picture(user.getProfilePicture())
                .plan(user.getPlan().getDisplayName())
                .build();
    }

    /** @param username whose list the row is in, since a transfer has two sides */
    public static Movement toMovement(Transaction transaction, String username) {
        boolean incoming = transaction.getType() == TransactionType.DEPOSIT;
        boolean failed = transaction.getStatus() == TransactionStatus.FAILED;
        TransactionCategory kind = TransactionCategory.of(transaction);
        TransactionCategory category = TransactionCategory.countedFor(transaction);

        Movement.MovementBuilder row = Movement.builder()
                .id(transaction.getId())
                .walletId(transaction.getWalletId())
                .amount(transaction.getAmount())
                .balanceLeft(transaction.getBalanceLeft())
                .currency(transaction.getCurrency())
                .incoming(incoming)
                .failed(failed)
                .failureReason(transaction.getFailureReason())
                .note(transaction.getNote())
                .card(transaction.getCard() == null ? null : transaction.getCard().label())
                .category(category)
                .tag(failed || category == kind ? null : category.getLabel())
                .icon(category.getIcon())
                .madeBy(transaction.getMadeBy())
                .createdOn(transaction.getCreatedOn());

        switch (kind) {
            case TRANSFER -> row
                    .title(AnalyticsService.counterpartyOf(transaction, username))
                    .action(transferred(transaction, incoming))
                    .person(true)
                    // Nothing arrives anywhere if the payment failed
                    .conversion(failed ? null : transaction.getConversion())
                    .otherSide(transaction.getCounterparty() + (incoming ? " sent" : " got"));
            case SUBSCRIPTION -> row
                    .title(planIn(transaction.getDescription()))
                    .action(kind.getWording())
                    .conversion(transaction.getConversion())
                    .otherSide("Plan price");
            case TOP_UP -> row
                    .title(kind.getWording())
                    .action("Top-up");
            case EXCHANGE, OWN_WALLETS, POCKET, ROUND_UP -> row
                    .title((incoming ? "From " : "To ") + transaction.getCounterparty())
                    .action(kind.getWording())
                    .conversion(transaction.getConversion())
                    .otherSide(incoming ? "You exchanged" : "You got");
            case GROCERIES, RESTAURANTS, TRANSPORT, SHOPPING, ENTERTAINMENT, HEALTH, TRAVEL, BILLS -> row
                    .title(transaction.getCounterparty())
                    .action(category.getLabel())
                    .tag(null);
            default -> row
                    .title(transaction.getDescription())
                    .action(incoming ? "Received" : "Paid");
        }
        return row.build();
    }

    /** Whoever shares a wallet and takes something for themselves, or puts it there, sends it to nobody. */
    private static String transferred(Transaction transaction, boolean incoming) {
        if (transaction.getMadeBy() != null && transaction.getMadeBy().equals(transaction.getCounterparty())) {
            return incoming ? "Added" : "Taken out";
        }
        return incoming ? "Received" : "Sent";
    }

    /** "Upgrade request for MONTHLY PREMIUM" and "Renewal of MONTHLY PREMIUM" were charges for the Premium plan. */
    private static String planIn(String description) {
        for (SubscriptionType plan : SubscriptionType.values()) {
            if (description.endsWith(" " + plan.name())) {
                return plan.getDisplayName() + " plan";
            }
        }
        return "Plan";
    }
}
