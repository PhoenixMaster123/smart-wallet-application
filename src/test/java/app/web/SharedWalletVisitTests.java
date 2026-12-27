package app.web;

import app.CommittedChanges;
import app.card.model.CardColour;
import app.card.model.Shop;
import app.card.service.CardService;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.wallet.model.Wallet;
import app.web.dto.CardRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every request is on its own here, like in a browser, so a page finds only what it has loaded itself. */
@AutoConfigureMockMvc
public class SharedWalletVisitTests extends CommittedChanges {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CardService cardService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private PaymentRequestService requestService;

    private static UserData as(User account) {
        return new UserData(account.getId(), account.getUsername(), "", UserRole.USER, true);
    }

    /** What the next page says about it. */
    private String send(MockHttpServletRequestBuilder form, User account) throws Exception {
        MvcResult sent = mockMvc.perform(form.with(csrf()).with(user(as(account))))
                .andExpect(status().is3xxRedirection()).andReturn();
        waitForNotifications();

        return (String) sent.getFlashMap().get(DialogForms.NOTICE);
    }

    private void open(User account, String... paths) throws Exception {
        for (String path : paths) {
            mockMvc.perform(get(path).with(user(as(account)))).andExpect(status().isOk());
        }
    }

    private Transaction latestOf(User account) {
        return transactionService.getLatestByUserId(account.getId(), 1).get(0);
    }

    @Test
    @DisplayName("Everything that can be done with a shared wallet works for somebody who does nothing else")
    void whenEveryRequestIsAlone_thenItWorks() throws Exception {
        User anna = register("anna2026");
        User boris = register("boris99");
        User clara = register("clara_m");

        assertThat(send(post("/wallets/shared").param("nickname", "Household").param("currency", "EUR")
                .param("username", "clara_m"), anna)).isEqualTo("Household is open, and clara_m is invited.");
        Wallet wallet = userService.getById(anna.getId()).getWallets().get(1);
        String household = "/wallets/" + wallet.getId();
        open(clara, "/wallets", "/notifications", "/home");
        assertThat(send(delete(household + "/invitation"), clara))
                .isEqualTo("You declined the invitation to Household.");
        open(anna, "/wallets", household + "/statement");

        assertThat(send(post(household + "/invited").param("username", "clara_m"), anna))
                .isEqualTo("clara_m is invited to Household.");
        assertThat(send(delete(household + "/invited"), anna))
                .isEqualTo("The invitation to clara_m is withdrawn.");
        send(post(household + "/invited").param("username", "boris99"), anna);
        assertThat(send(put(household + "/membership"), boris))
                .isEqualTo("You share Household with anna2026 now.");

        assertThat(send(post(household + "/top-ups").param("amount", "50"), boris))
                .isEqualTo("€50.00 added to Household.");
        cardService.pay(boris, cardService.create(boris, CardRequest.builder().name("Groceries")
                .wallet(wallet.getId()).colour(CardColour.INDIGO).build()).getId(),
                Shop.CORNER_MARKET, new BigDecimal("12.50"));
        waitForNotifications();
        assertThat(send(put(household + "/nickname").param("nickname", "Flat"), boris))
                .isEqualTo("The wallet is now called Flat.");
        for (User person : new User[] {anna, boris}) {
            open(person, "/wallets", "/home", "/cards", "/transactions", "/transactions/statement", "/analytics",
                    "/budgets", "/pockets", "/transfers", "/requests", "/requests/split", "/requests/link",
                    "/scheduled", "/exchange", "/subscriptions", "/notifications", "/close-account",
                    household + "/statement", "/transactions/" + latestOf(person).getId());
        }
        assertThat(send(put("/transactions/" + latestOf(anna).getId() + "/category")
                .param("category", "BILLS"), anna)).isEqualTo("This payment is in Bills now.");

        send(post("/requests").param("username", "clara_m").param("amount", "2.50")
                .param("wallet", wallet.getId().toString()), boris);
        send(post("/requests/" + requestService.getOpen(clara.getId()).get(0).id() + "/payment")
                .param("wallet", walletOf(clara).toString()), clara);
        assertThat(latestOf(anna).getMadeBy()).isEqualTo("boris99");

        assertThat(send(patch(household + "/frozen").param("frozen", "true"), anna))
                .isEqualTo("Flat is frozen. It cannot send or receive money.");
        assertThat(send(patch(household + "/frozen").param("frozen", "false"), boris))
                .isEqualTo("Flat can be used again.");
        assertThat(send(delete(household + "/membership").param("balance", "40.00"), anna))
                .isEqualTo("You have left Flat.");
        open(boris, "/wallets", "/notifications", household + "/statement");
        open(anna, "/wallets", "/transactions", "/transactions/statement", "/transactions/" + latestOf(anna).getId());

        send(post("/transfers").param("walletId", wallet.getId().toString()).param("recipientUsername", "clara_m")
                .param("amount", "40"), boris);
        assertThat(send(delete(household + "/membership").param("balance", "0.00"), boris))
                .isEqualTo("Flat is closed.");
        open(boris, "/wallets", "/transactions", "/transactions/" + latestOf(boris).getId());
    }
}
