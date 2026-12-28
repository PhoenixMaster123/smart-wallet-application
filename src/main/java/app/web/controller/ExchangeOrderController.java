package app.web.controller;

import app.exception.RejectedException;
import app.exchange.model.ExchangeOrder;
import app.exchange.service.ExchangeOrderService;
import app.language.Texts;
import app.security.UserData;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.ExchangeOrderRequest;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** Exchanges that wait for a better rate, between the two wallets that are chosen on the exchange page. */
@Controller
@RequestMapping("/exchange/orders")
public class ExchangeOrderController {

    private final UserService userService;
    private final ExchangeOrderService orderService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public ExchangeOrderController(UserService userService, ExchangeOrderService orderService,
                                   DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.orderService = orderService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @PostMapping
    public String create(@Valid ExchangeOrderRequest exchangeOrderRequest, BindingResult bindingResult,
                         @RequestParam(required = false) String days, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        UUID from = exchangeOrderRequest.getFrom();
        UUID to = exchangeOrderRequest.getTo();
        String page = ExchangeController.addressWith(from, to, days);

        return dialogForms.submit("exchange-order", bindingResult, redirectAttributes, page, () -> {
            if (from == null || to == null) {
                throw new RejectedException("Choose two wallets first.");
            }
            ExchangeOrder order = orderService.create(
                    userService.getById(userData.getUserId()), exchangeOrderRequest);

            return Texts.of("%s will be exchanged when %s.", amountOf(order), format.exactRate(order.getTarget(),
                    order.getFromWallet().getCurrency(), order.getToWallet().getCurrency()));
        });
    }

    @DeleteMapping("/{id}")
    public String cancel(@PathVariable UUID id, @RequestParam(required = false) UUID from,
                         @RequestParam(required = false) UUID to, @RequestParam(required = false) String days,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, ExchangeController.addressWith(from, to, days), () ->
                Texts.of("%s will not be exchanged.",
                        amountOf(orderService.cancel(userService.getById(userData.getUserId()), id))));
    }

    private String amountOf(ExchangeOrder order) {
        return format.money(order.getAmount(), order.getFromWallet().getCurrency());
    }
}
