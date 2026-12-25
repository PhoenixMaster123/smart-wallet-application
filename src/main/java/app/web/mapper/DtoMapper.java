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
        TransactionCategory category = TransactionCategory.of(transaction);

        Movement.MovementBuilder row = Movement.builder()
                .id(transaction.getId())
                .walletId(incoming ? transaction.getReceiver() : transaction.getSender())
                .amount(transaction.getAmount())
                .balanceLeft(transaction.getBalanceLeft())
                .currency(transaction.getCurrency())
                .incoming(incoming)
                .failed(transaction.getStatus() == TransactionStatus.FAILED)
                .failureReason(transaction.getFailureReason())
                .note(transaction.getNote())
                .icon(category.getIcon())
                .createdOn(transaction.getCreatedOn());

        switch (category) {
            case TRANSFER -> row
                    .title(AnalyticsService.counterpartyOf(transaction, username))
                    .action(incoming ? "Received" : "Sent")
                    .person(true);
            case SUBSCRIPTION -> row
                    .title(planIn(transaction.getDescription()))
                    .action(category.getWording());
            case TOP_UP -> row
                    .title(category.getWording())
                    .action("Top-up");
            default -> row
                    .title(transaction.getDescription())
                    .action(incoming ? "Received" : "Paid");
        }
        return row.build();
    }

    /** "Upgrade request for MONTHLY PREMIUM" was the charge for the Premium plan. */
    private static String planIn(String description) {
        for (SubscriptionType plan : SubscriptionType.values()) {
            if (description.endsWith(" " + plan.name())) {
                return plan.getDisplayName() + " plan";
            }
        }
        return "Plan";
    }
}
