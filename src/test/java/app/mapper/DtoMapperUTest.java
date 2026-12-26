package app.mapper;

import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionType;
import app.transaction.model.CardUsed;
import app.transaction.model.Conversion;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.user.model.User;
import app.web.dto.EditProfileRequest;
import app.web.mapper.DtoMapper;
import app.web.view.CurrentUser;
import app.web.view.Movement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
public class DtoMapperUTest {

    private static Transaction transaction(TransactionType type, TransactionStatus status, String description) {
        return Transaction.builder()
                .id(UUID.randomUUID())
                .type(type)
                .status(status)
                .description(description)
                .amount(new BigDecimal("12.75"))
                .balanceLeft(new BigDecimal("7.25"))
                .currency(Currency.getInstance("EUR"))
                .createdOn(LocalDateTime.of(2026, 12, 24, 18, 30))
                .build();
    }

    @Test
    void fromUserToEditProfileRequest_whenPassUser_thenReturnEditProfileRequestWithSameData() {

        // Given
        User user = User.builder()
                .firstName("John")
                .lastName("Doe")
                .email("johndoe@example.com")
                .profilePicture("www.example.com")
                .build();

        // When
        EditProfileRequest request = DtoMapper.fromUser(user);

        // Then
        assertEquals("John", request.getFirstName());
        assertEquals("Doe", request.getLastName());
        assertEquals("johndoe@example.com", request.getEmail());
        assertEquals("www.example.com", request.getProfilePicture());
    }

    /* ------------------------------------------------------------ toMovement */

    @Test
    @DisplayName("A sent transfer is titled with the person it went to")
    void whenToMovement_andTheUserSentIt_thenTheRecipientIsTheTitle() {
        Movement row = DtoMapper.toMovement(transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                "Transfer Vik1234 <> ivan123 (12.75 EUR)"), "Vik1234");

        assertThat(row.getTitle()).isEqualTo("ivan123");
        assertThat(row.getAction()).isEqualTo("Sent");
        assertThat(row.isPerson()).isTrue();
        assertThat(row.isIncoming()).isFalse();
        assertThat(row.isFailed()).isFalse();
    }

    @Test
    void whenToMovement_andTheUserReceivedIt_thenTheSenderIsTheTitle() {
        Movement row = DtoMapper.toMovement(transaction(TransactionType.DEPOSIT, TransactionStatus.SUCCEEDED,
                "Transfer Vik1234 <> ivan123 (12.75 EUR)"), "ivan123");

        assertThat(row.getTitle()).isEqualTo("Vik1234");
        assertThat(row.getAction()).isEqualTo("Received");
        assertThat(row.isIncoming()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Upgrade request for YEARLY ULTIMATE", "Renewal of MONTHLY ULTIMATE"})
    @DisplayName("A plan charge names the plan the way the plans page does")
    void whenToMovement_andItIsAPlanCharge_thenThePlanIsTheTitle(String description) {
        Transaction charge = transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED, description);
        charge.setCategory(description.startsWith("Renewal") ? TransactionCategory.SUBSCRIPTION : null);

        Movement row = DtoMapper.toMovement(charge, "Vik1234");

        assertThat(row.getTitle()).isEqualTo("Ultimate plan");
        assertThat(row.getAction()).isEqualTo("Plan payment");
        assertThat(row.getIcon()).isEqualTo("crown");
        assertThat(row.isPerson()).isFalse();
    }

    @Test
    void whenToMovement_andItIsATopUp_thenItSaysMoneyWasAdded() {
        Movement row = DtoMapper.toMovement(transaction(TransactionType.DEPOSIT, TransactionStatus.SUCCEEDED,
                "Top-up 12.75 EUR"), "Vik1234");

        assertThat(row.getTitle()).isEqualTo("Money added");
        assertThat(row.getIcon()).isEqualTo("plus");
    }

    @Test
    @DisplayName("A failed movement carries its reason, and an unknown one its own description")
    void whenToMovement_andItFailedOrIsUnknown_thenNothingIsLost() {
        Transaction failed = transaction(TransactionType.WITHDRAWAL, TransactionStatus.FAILED, "Yearly check");
        failed.setFailureReason("Not enough funds");

        Movement row = DtoMapper.toMovement(failed, "Vik1234");

        assertThat(row.isFailed()).isTrue();
        assertThat(row.getFailureReason()).isEqualTo("Not enough funds");
        assertThat(row.getTitle()).isEqualTo("Yearly check");
    }

    @Test
    @DisplayName("A card payment is titled with the shop and says which card it was")
    void whenToMovement_andACardPaid_thenShopCategoryAndCardAreShown() {
        Transaction payment = transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                "Card payment at Corner Market");
        payment.setCategory(TransactionCategory.GROCERIES);
        payment.setCounterparty("Corner Market");
        payment.setCard(new CardUsed(UUID.randomUUID(), "Everyday", "0421"));

        Movement row = DtoMapper.toMovement(payment, "Vik1234");

        assertThat(row.getTitle()).isEqualTo("Corner Market");
        assertThat(row.getAction()).isEqualTo("Groceries");
        assertThat(row.getIcon()).isEqualTo("shopping-cart");
        assertThat(row.getCard()).isEqualTo("Everyday •• 0421");
        assertThat(row.isPerson()).isFalse();
    }

    @Test
    @DisplayName("A shop shows the category that was chosen instead of its own")
    void whenToMovement_andAPaymentIsInAnotherCategory_thenThatOneIsShown() {
        Transaction payment = transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                "Card payment at Corner Market");
        payment.setCategory(TransactionCategory.GROCERIES);
        payment.setChosenCategory(TransactionCategory.RESTAURANTS);
        payment.setCounterparty("Corner Market");

        Movement row = DtoMapper.toMovement(payment, "Vik1234");

        assertThat(row.getTitle()).isEqualTo("Corner Market");
        assertThat(row.getAction()).isEqualTo("Restaurants");
        assertThat(row.getTag()).as("the action says it already").isNull();
        assertThat(row.getIcon()).isEqualTo("utensils");
        assertThat(row.getCategory()).isEqualTo(TransactionCategory.RESTAURANTS);
    }

    @ParameterizedTest(name = "{0}: {2}, {3}")
    @DisplayName("Everything else keeps its words and says the category as well, unless it failed")
    @CsvSource({
            "TRANSFER,     SUCCEEDED, Sent,         Bills",
            "SUBSCRIPTION, SUCCEEDED, Plan payment, Bills",
            "OTHER,        SUCCEEDED, Paid,         Bills",
            "TRANSFER,     FAILED,    Sent,         ",
    })
    void whenToMovement_andSomethingElseIsInAnotherCategory_thenItSaysBoth(
            TransactionCategory kind, TransactionStatus status, String action, String tag) {
        Transaction payment = transaction(TransactionType.WITHDRAWAL, status, "Renewal of MONTHLY ULTIMATE");
        payment.setCategory(kind);
        payment.setChosenCategory(TransactionCategory.BILLS);
        payment.setCounterparty("ivan123");

        Movement row = DtoMapper.toMovement(payment, "Vik1234");

        assertThat(row.getAction()).isEqualTo(action);
        assertThat(row.getTag()).isEqualTo(tag);
        assertThat(row.getIcon()).isEqualTo("zap");
    }

    @Test
    void whenToMovement_andNothingWasChosen_thenThereIsNothingToAdd() {
        Movement row = DtoMapper.toMovement(transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                "Transfer Vik1234 <> ivan123 (12.75 EUR)"), "Vik1234");

        assertThat(row.getTag()).isNull();
        assertThat(row.getCategory()).isEqualTo(TransactionCategory.TRANSFER);
    }

    @Test
    @DisplayName("A round-up names the pocket, and that the money came from a payment")
    void whenToMovement_andChangeWasPutAside_thenThePocketIsShown() {
        Transaction change = transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCEEDED,
                "Round-up to pocket Holiday");
        change.setCategory(TransactionCategory.ROUND_UP);
        change.setCounterparty("Holiday");

        Movement row = DtoMapper.toMovement(change, "Vik1234");

        assertThat(row.getTitle()).isEqualTo("To Holiday");
        assertThat(row.getAction()).isEqualTo("Round-up");
        assertThat(row.getIcon()).isEqualTo("coins");
    }

    private static Transaction converted(TransactionType type, TransactionCategory category) {
        Transaction transaction = transaction(type, TransactionStatus.SUCCEEDED, "Upgrade request for MONTHLY PREMIUM");
        transaction.setCategory(category);
        transaction.setCounterparty("Dollars");
        transaction.setConversion(new Conversion(new BigDecimal("13.63"), Currency.getInstance("USD"),
                new BigDecimal("1.0695"), null));
        return transaction;
    }

    @ParameterizedTest(name = "{0} as {1}: {2}, {4}")
    @DisplayName("Both sides of a conversion say what the other amount was")
    @CsvSource({
            "EXCHANGE,     WITHDRAWAL, To Dollars,   Exchange,             You got,       EUR, USD",
            "EXCHANGE,     DEPOSIT,    From Dollars, Exchange,             You exchanged, USD, EUR",
            "OWN_WALLETS,  WITHDRAWAL, To Dollars,   Between your wallets, You got,       EUR, USD",
            "TRANSFER,     WITHDRAWAL, Dollars,      Sent,                 Dollars got,   EUR, USD",
            "TRANSFER,     DEPOSIT,    Dollars,      Received,             Dollars sent,  USD, EUR",
            "SUBSCRIPTION, WITHDRAWAL, Premium plan, Plan payment,         Plan price,    EUR, USD",
    })
    void whenToMovement_andMoneyWasConverted_thenTheOtherAmountIsExplained(
            TransactionCategory category, TransactionType type, String title, String action, String otherSide,
            Currency paidIn, Currency arrivedIn) {

        Movement row = DtoMapper.toMovement(converted(type, category), "Vik1234");

        assertThat(row.getTitle()).isEqualTo(title);
        assertThat(row.getAction()).isEqualTo(action);
        assertThat(row.getOtherSide()).isEqualTo(otherSide);
        assertThat(row.getConversion().amount()).isEqualByComparingTo("13.63");
        assertThat(row.getPaidIn()).isEqualTo(paidIn);
        assertThat(row.getArrivedIn()).isEqualTo(arrivedIn);
    }

    @Test
    @DisplayName("Nothing arrives if a transfer fails, so no arriving amount is shown")
    void whenToMovement_andTheConvertedTransferFailed_thenThereIsNoConversion() {
        Transaction failed = converted(TransactionType.WITHDRAWAL, TransactionCategory.TRANSFER);
        failed.setStatus(TransactionStatus.FAILED);

        assertThat(DtoMapper.toMovement(failed, "Vik1234").getConversion()).isNull();
    }

    /* --------------------------------------------------------- toCurrentUser */

    @Test
    void whenToCurrentUser_thenTheFullNameIsUsedAndTheUsernameStandsInForIt() {
        User user = User.builder()
                .id(UUID.randomUUID())
                .username("Vik1234")
                .subscriptions(List.of(Subscription.builder().type(SubscriptionType.PREMIUM).build()))
                .build();

        assertThat(DtoMapper.toCurrentUser(user).getDisplayName()).isEqualTo("Vik1234");

        user.setFirstName("Viktor");
        user.setLastName("Todorov");
        CurrentUser named = DtoMapper.toCurrentUser(user);

        assertThat(named.getDisplayName()).isEqualTo("Viktor Todorov");
        assertThat(named.getPlan()).isEqualTo("Premium");
    }
}
