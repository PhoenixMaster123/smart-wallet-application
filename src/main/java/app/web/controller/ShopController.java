package app.web.controller;

import app.card.model.RecurringPayment;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.RecurringPaymentService;
import app.exception.NotFoundException;
import app.language.Texts;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.service.UserService;
import app.web.DialogForms;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** What people decide about the shops that charge their cards, on the page with the cards and on that of a payment. */
@Controller
public class ShopController {

    private static final String CARDS = "/cards";

    private final UserService userService;
    private final BlockedShopService blockedShopService;
    private final RecurringPaymentService recurringService;
    private final TransactionService transactionService;
    private final DialogForms dialogForms;

    @Autowired
    public ShopController(UserService userService, BlockedShopService blockedShopService,
                          RecurringPaymentService recurringService, TransactionService transactionService,
                          DialogForms dialogForms) {
        this.userService = userService;
        this.blockedShopService = blockedShopService;
        this.recurringService = recurringService;
        this.transactionService = transactionService;
        this.dialogForms = dialogForms;
    }

    @PatchMapping("/cards/shops/{shop}")
    public String setBlocked(@PathVariable Shop shop, @RequestParam boolean blocked,
                             @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, CARDS, () -> setBlocked(userData, shop, blocked));
    }

    /** The shop where this payment was made. */
    @PatchMapping("/transactions/{id}/shop")
    public String setBlocked(@PathVariable UUID id, @RequestParam boolean blocked,
                             @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, "/transactions/" + id, () -> {
            Transaction payment = transactionService.getOwnById(id, userData.getUserId());
            Shop shop = Shop.of(payment)
                    .orElseThrow(() -> new NotFoundException("Transaction " + id + " was not made at a shop"));

            return setBlocked(userData, shop, blocked);
        });
    }

    private String setBlocked(UserData userData, Shop shop, boolean blocked) {

        blockedShopService.setBlocked(userService.getById(userData.getUserId()), shop, blocked);

        return Texts.of(blocked ? "%s is blocked. Your cards decline what it charges."
                : "%s can charge your cards again.", shop.getDisplayName());
    }

    @DeleteMapping("/cards/recurring/{id}")
    public String end(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                      RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, CARDS, () -> {
            RecurringPayment ended = recurringService.end(userService.getById(userData.getUserId()), id);

            return Texts.of("%s no longer charges %s.",
                    ended.getShop().getDisplayName(), ended.getCard().getName());
        });
    }
}
