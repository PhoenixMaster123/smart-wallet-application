package app.web;

import app.subscription.model.SubscriptionType;
import app.user.model.User;
import app.wallet.model.Wallet;
import app.wallet.model.WalletStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Currency;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

public class WalletPagesTests extends SignedInPages {

    private static final Currency EUR = Currency.getInstance("EUR");

    private User anna;

    private User boris;

    @BeforeEach
    void setUp() {
        boris = register("boris99");
        anna = register("anna2026");
    }

    private String wallet(User account, String action) {
        return "/wallets/" + walletOf(account).getId() + action;
    }

    @Test
    @DisplayName("The page shows the user's own wallets and nobody else's")
    void whenWalletsPage_thenOnlyTheUsersOwnAreListed() throws Exception {
        String html = page("/wallets", anna);

        assertThat(html).contains(walletOf(anna).getId().toString(), "€20", "Nothing has moved in this wallet yet")
                .doesNotContain(walletOf(boris).getId().toString());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"50|70.00|€50.00 added", "12.5|32.50|€12.50 added", "0,25|20.25|€0.25 added",
            ".5|20.50|€0.50 added"})
    @DisplayName("Added money is confirmed, in the balance and in the wallet's activity")
    void whenMoneyIsAdded_thenThePageShowsIt(String typed, String balance, String notice) throws Exception {
        String html = sendAndFollow(post(wallet(anna, "/top-ups")).param("amount", typed), anna);

        assertThat(html).contains(notice + " to Vault Zero", "Money added");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo(balance);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"''|Enter an amount", "0|above zero", "-5|above zero", "0.005|two decimals",
            "1,000|two decimals", "ten|like 12.50", "1e5|like 12.50", "9999999999|like 12.50"})
    @DisplayName("An amount that cannot be used opens the dialog again, with what was typed and why")
    void whenTheAmountIsWrong_thenTheDialogOpensAgain(String typed, String reason) throws Exception {
        String html = sendAndFollow(post(wallet(anna, "/top-ups")).param("amount", typed), anna);

        assertThat(html).contains("data-open-now=\"true\"", reason, "aria-invalid=\"true\"");
        if (!typed.isEmpty()) {
            assertThat(html).contains("value=\"" + (typed.equals("1,000") ? "1.000" : typed) + "\"");
        }
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("Wallets of other users answer as if they did not exist, whatever is asked of them")
    void whenTheWalletIsSomebodyElses_thenNothingIsFound() throws Exception {
        assertThat(send(post(wallet(boris, "/top-ups")).param("amount", "5"), anna).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(send(put(wallet(boris, "/nickname")).param("nickname", "Mine"), anna).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(send(patch(wallet(boris, "/frozen")).param("frozen", "true"), anna).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(send(patch(wallet(boris, "/main")), anna).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(patch("/wallets/" + UUID.randomUUID() + "/main"), anna).getResponse().getStatus())
                .isEqualTo(404);

        Wallet untouched = walletOf(reload(boris));
        assertThat(untouched.getNickname()).isEqualTo("Vault Zero");
        assertThat(untouched.getStatus()).isEqualTo(WalletStatus.ACTIVE);
        assertThat(untouched.getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("The Standard plan offers no second wallet, and asking for one anyway is refused")
    void whenThePlanIsFull_thenNoWalletIsOpened() throws Exception {
        assertThat(page("/wallets", anna)).contains("Your Standard plan includes 1 wallet", "See larger plans")
                .doesNotContain("Open another wallet");

        send(post("/wallets").param("nickname", "Holiday"), anna);

        assertThat(reload(anna).getWallets()).hasSize(1);
    }

    @Test
    void whenThePlanAllowsIt_thenAnEmptyWalletOpensAndTheMainOneStaysFirst() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);

        String html = sendAndFollow(post("/wallets").param("nickname", " Holiday "), anna);

        assertThat(html).contains("Holiday is open.", "2 wallets open", "€0").doesNotContain("Open another wallet");
        assertThat(reload(anna).getWallets()).extracting(Wallet::getNickname).containsExactly("Vault Zero", "Holiday");
    }

    @Test
    void whenAWalletIsOpenedWithoutAName_thenTheDialogSaysSo() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);

        assertThat(sendAndFollow(post("/wallets").param("nickname", " "), anna))
                .contains("Give the wallet a name", "data-open-now=\"true\"");
    }

    @Test
    @DisplayName("A name is shown as typed, markup included")
    void whenRenamed_thenTheNameIsEscaped() throws Exception {
        String html = sendAndFollow(put(wallet(anna, "/nickname")).param("nickname", "<b>Rent</b>"), anna);

        assertThat(html).contains("The wallet is now called &lt;b&gt;Rent&lt;/b&gt;.").doesNotContain("<b>Rent");
    }

    @Test
    void whenFrozen_thenMoneyCanNeitherLeaveNorArrive_untilItIsUnfrozen() throws Exception {
        assertThat(sendAndFollow(patch(wallet(anna, "/frozen")).param("frozen", "true"), anna))
                .contains("Vault Zero is frozen", "Unfreeze").doesNotContain("href=\"/transfers?wallet=");
        assertThat(sendAndFollow(post(wallet(anna, "/top-ups")).param("amount", "5"), anna))
                .contains("Unfreeze it before you add money");

        assertThat(sendAndFollow(patch(wallet(anna, "/frozen")).param("frozen", "false"), anna))
                .contains("Vault Zero can be used again");
        assertThat(walletOf(reload(anna)).getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("The new main wallet comes first, and only it is marked")
    void whenAnotherWalletIsMadeTheMainOne_thenItComesFirst() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID holiday = walletService.open(anna, "Holiday", EUR).getId();

        String html = sendAndFollow(patch("/wallets/" + holiday + "/main"), anna);

        assertThat(html).contains("Holiday is your main wallet now.").containsOnlyOnce("badge-iris");
        assertThat(walletOf(reload(anna)).getId()).isEqualTo(holiday);
    }

    @Test
    @DisplayName("A frozen wallet cannot become the main one")
    void whenAFrozenWalletIsMadeTheMainOne_thenThePageSaysWhyNot() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID holiday = walletService.open(anna, "Holiday", EUR).getId();
        walletService.setFrozen(anna, holiday, true);

        assertThat(sendAndFollow(patch("/wallets/" + holiday + "/main"), anna))
                .contains("Unfreeze Holiday before", "role=\"alert\"");
    }

    @Test
    @DisplayName("Sending from a wallet preselects it in the form")
    void whenSendIsChosenOnAWallet_thenTheFormStartsWithIt() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);
        UUID holiday = walletService.open(anna, "Holiday", EUR).getId();
        forget();

        assertThat(page("/transfers?wallet=" + holiday, anna))
                .containsPattern("<option value=\"" + holiday + "\"\\s+selected=\"selected\"");
    }

    @Test
    @DisplayName("On a monthly plan, the yearly page offers the same plan with yearly billing")
    void whenThePlanIsMonthly_thenYearlyBillingIsOffered() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);

        assertThat(page("/subscriptions", anna)).contains("Your plan").doesNotContain("Switch to yearly billing");
        assertThat(page("/subscriptions?period=YEARLY", anna)).contains("Switch to yearly billing");
    }

    @Test
    void whenThePlanInUseIsBoughtAgain_thenThePageSaysThatNothingWasCharged() throws Exception {
        anna = switchTo(SubscriptionType.PREMIUM, anna);

        String html = send(post("/subscriptions").param("subscriptionType", "PREMIUM").param("period", "MONTHLY")
                .param("walletId", walletOf(anna).getId().toString()), anna).getResponse().getContentAsString();

        assertThat(html).contains("You already have the Premium plan. Nothing was charged.");
    }
}
