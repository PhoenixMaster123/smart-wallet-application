package app.web;

import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionPeriod;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.web.dto.TransactionFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class TransactionFilterUTest {

    private static final UUID WALLET = UUID.fromString("0642dd9b-bd24-48c6-b874-87d02be410ec");

    @Test
    void whenNothingIsFiltered_thenTheAddressHasNoQuery() {
        TransactionFilter filter = TransactionFilter.builder().q("  ").build();

        assertThat(filter.toQuery()).isEmpty();
        assertThat(filter.isActive()).isFalse();
    }

    @Test
    @DisplayName("Everything that is filtered is in the address, and text cannot add parts of its own")
    void whenSeveralThingsAreFiltered_thenAllOfThemAreInTheQuery() {
        TransactionFilter filter = TransactionFilter.builder()
                .q(" Pizza & beer=50% ").wallet(WALLET).type(TransactionType.WITHDRAWAL)
                .status(TransactionStatus.FAILED).period(TransactionPeriod.LAST_MONTH)
                .category(TransactionCategory.BILLS).build();

        assertThat(filter.isActive()).isTrue();
        assertThat(filter.toQuery()).isEqualTo("?q=Pizza%20%26%20beer%3D50%25&wallet=" + WALLET
                + "&type=WITHDRAWAL&status=FAILED&period=LAST_MONTH&category=BILLS");
    }

    @Test
    @DisplayName("Choosing something else replaces one part and keeps the others")
    void whenOnePartChanges_thenTheOthersStay() {
        TransactionFilter filter = TransactionFilter.builder()
                .q("ivan").type(TransactionType.DEPOSIT).build();

        assertThat(filter.with("type", TransactionType.WITHDRAWAL)).isEqualTo("?q=ivan&type=WITHDRAWAL");
        assertThat(filter.with("status", TransactionStatus.FAILED)).isEqualTo("?q=ivan&type=DEPOSIT&status=FAILED");
        assertThat(filter.with("type", null)).isEqualTo("?q=ivan");
        assertThat(filter.with("page", 2)).isEqualTo("?q=ivan&type=DEPOSIT&page=2");
        assertThat(filter.toQuery()).isEqualTo("?q=ivan&type=DEPOSIT");
    }
}
