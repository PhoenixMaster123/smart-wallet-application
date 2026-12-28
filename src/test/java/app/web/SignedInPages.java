package app.web;

import app.security.UserData;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.SubscriptionService;
import app.user.model.Country;
import app.user.model.User;
import app.user.model.UserRole;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.RegisterRequest;
import app.web.dto.UpgradeRequest;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What tests need to use the pages as somebody who is signed in. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
abstract class SignedInPages {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected UserService userService;

    @Autowired
    protected WalletService walletService;

    @Autowired
    protected SubscriptionService subscriptionService;

    @Autowired
    protected EntityManager entityManager;

    /** Every request loads what it needs, so nothing may be left over from the setup. */
    protected void forget() {
        entityManager.flush();
        entityManager.clear();
    }

    protected User register(String username) {
        User user = userService.register(RegisterRequest.builder()
                .username(username).password("123123").country(Country.BULGARIA).build());
        forget();
        return userService.getById(user.getId());
    }

    protected User reload(User account) {
        forget();
        return userService.getById(account.getId());
    }

    protected static Wallet walletOf(User account) {
        return account.getWallets().get(0);
    }

    /** Puts the user on another plan, with enough money to pay for it. */
    protected User switchTo(SubscriptionType plan, User account) {
        BigDecimal price = plan.priceFor(SubscriptionPeriod.MONTHLY);
        walletService.topUp(account, walletOf(account).getId(), price);
        subscriptionService.upgrade(account, UpgradeRequest.builder()
                .period(SubscriptionPeriod.MONTHLY).walletId(walletOf(account).getId()).build(), plan);
        forget();
        return userService.getById(account.getId());
    }

    protected static UserData as(User account, UserRole role) {
        return new UserData(account.getId(), account.getUsername(), "", role, true);
    }

    /** What somebody reads on a page, on one line. */
    protected static String text(String html) {
        // A balance is set in two sizes
        return html.replace("<span class=\"minor\">", "").replaceAll("(?s)<(script|style|svg).*?</\\1>", " ")
                .replaceAll("(?<=\\d)</span>(?=\\.\\d\\d)", "").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
    }

    protected String page(String path, User account) throws Exception {
        return page(path, account, UserRole.USER);
    }

    protected String page(String path, User account, UserRole role) throws Exception {
        return mockMvc.perform(get(path).with(user(as(account, role))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    protected MvcResult send(MockHttpServletRequestBuilder form, User account) throws Exception {
        MvcResult result = mockMvc.perform(form.with(csrf()).with(user(as(account, UserRole.USER)))).andReturn();
        if (result.getResolvedException() == null) {
            forget();
        }
        return result;
    }

    /** Sends a form and returns the page the browser is redirected to. */
    protected String sendAndFollow(MockHttpServletRequestBuilder form, User account) throws Exception {
        MvcResult sent = send(form, account);
        MockHttpServletRequestBuilder next = get(sent.getResponse().getRedirectedUrl());
        if (!sent.getFlashMap().isEmpty()) {
            next.flashAttrs(sent.getFlashMap());
        }
        return mockMvc.perform(next.with(user(as(account, UserRole.USER))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
