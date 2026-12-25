package app.web.mapper;

import app.analytics.service.AnalyticsService;
import app.subscription.model.SubscriptionType;
import app.transaction.model.Transaction;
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
                .plan(user.getSubscriptions().isEmpty()
                        ? SubscriptionType.DEFAULT.getDisplayName()
                        : user.getSubscriptions().get(0).getType().getDisplayName())
                .build();
    }

    /** @param username whose list the row is in, since a transfer has two sides */
    public static Movement toMovement(Transaction transaction, String username) {
        boolean incoming = transaction.getType() == TransactionType.DEPOSIT;

        Movement.MovementBuilder row = Movement.builder()
                .id(transaction.getId())
                .amount(transaction.getAmount())
                .balanceLeft(transaction.getBalanceLeft())
                .currency(transaction.getCurrency())
                .incoming(incoming)
                .failed(transaction.getStatus() == TransactionStatus.FAILED)
                .failureReason(transaction.getFailureReason())
                .createdOn(transaction.getCreatedOn());

        switch (AnalyticsService.categoryOf(transaction)) {
            case AnalyticsService.CATEGORY_TRANSFERS -> row
                    .title(AnalyticsService.counterpartyOf(transaction, username))
                    .action(incoming ? "Received" : "Sent")
                    .person(true);
            case AnalyticsService.CATEGORY_SUBSCRIPTIONS -> row
                    .title(planIn(transaction.getDescription()))
                    .action("Plan payment")
                    .icon("crown");
            case AnalyticsService.CATEGORY_TOP_UPS -> row
                    .title("Money added")
                    .action("Top-up")
                    .icon("plus");
            default -> row
                    .title(transaction.getDescription())
                    .action(incoming ? "Received" : "Paid")
                    .icon("receipt-text");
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
