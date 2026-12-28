package app.web.controller;

import app.group.model.GroupBill;
import app.group.service.SettlementService;
import app.language.Texts;
import app.request.model.PaymentRequest;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.SettleRequest;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** Settling up with somebody in a group. The page is the one of the group. */
@Controller
@RequestMapping("/groups/{id}/members/{memberId}")
public class SettlementController {

    private static final String PAGE = "/groups/%s";

    private final UserService userService;
    private final SettlementService settlementService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public SettlementController(UserService userService, SettlementService settlementService, DialogForms dialogForms,
                                ViewFormat format) {
        this.userService = userService;
        this.settlementService = settlementService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @PostMapping("/payment")
    public String pay(@PathVariable UUID id, @PathVariable UUID memberId, @Valid SettleRequest settleRequest,
                      BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                      RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("pay-" + memberId, bindingResult, redirectAttributes, PAGE.formatted(id),
                () -> "/transactions/"
                        + settlementService.pay(signedIn(userData), id, memberId, settleRequest).getId());
    }

    @PostMapping("/request")
    public String ask(@PathVariable UUID id, @PathVariable UUID memberId, @Valid SettleRequest settleRequest,
                      BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                      RedirectAttributes redirectAttributes) {
        return dialogForms.submit("ask-" + memberId, bindingResult, redirectAttributes, PAGE.formatted(id), () -> {
            PaymentRequest request = settlementService.ask(signedIn(userData), id, memberId, settleRequest);

            return Texts.of("You requested %s from %s.",
                    format.money(request.getAmount(), request.getWallet().getCurrency()),
                    request.getPayer().getUsername());
        });
    }

    @PostMapping("/settled")
    public String markAsPaid(@PathVariable UUID id, @PathVariable UUID memberId, @Valid SettleRequest settleRequest,
                             BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                             RedirectAttributes redirectAttributes) {
        return dialogForms.submit("settled-" + memberId, bindingResult, redirectAttributes, PAGE.formatted(id), () -> {
            GroupBill settled = settlementService.markAsPaid(signedIn(userData), id, memberId, settleRequest);

            return Texts.of("%s from %s is marked as paid.",
                    format.money(settled.getAmount(), settled.getGroup().getCurrency()),
                    settled.getPaidBy().getUsername());
        });
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
