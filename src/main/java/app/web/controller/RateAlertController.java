package app.web.controller;

import app.exception.RejectedException;
import app.exchange.model.RateAlert;
import app.exchange.service.RateAlertService;
import app.language.Texts;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.service.WalletService;
import app.web.DialogForms;
import app.web.dto.RateAlertRequest;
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

/** Alerts are set on the exchange page, for the currencies of the two wallets that are chosen there. */
@Controller
@RequestMapping("/exchange/alerts")
public class RateAlertController {

    private final UserService userService;
    private final WalletService walletService;
    private final RateAlertService alertService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public RateAlertController(UserService userService, WalletService walletService, RateAlertService alertService,
                               DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.walletService = walletService;
        this.alertService = alertService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @PostMapping
    public String create(@Valid RateAlertRequest rateAlertRequest, BindingResult bindingResult,
                         @RequestParam(required = false) String days, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        UUID from = rateAlertRequest.getFrom();
        UUID to = rateAlertRequest.getTo();
        String page = ExchangeController.addressWith(from, to, days);

        return dialogForms.submit("rate-alert", bindingResult, redirectAttributes, page, () -> {
            if (from == null || to == null) {
                throw new RejectedException("Choose two wallets first.");
            }
            User user = userService.getById(userData.getUserId());
            RateAlert alert = alertService.create(user, walletService.getOwn(user, from).getCurrency(),
                    walletService.getOwn(user, to).getCurrency(), rateAlertRequest.getRate());

            return Texts.of("You will be told when %s.",
                    format.exactRate(alert.getTarget(), alert.getFromCurrency(), alert.getToCurrency()));
        });
    }

    @DeleteMapping("/{id}")
    public String delete(@PathVariable UUID id, @RequestParam(required = false) UUID from,
                         @RequestParam(required = false) UUID to, @RequestParam(required = false) String days,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, ExchangeController.addressWith(from, to, days), () -> {
            alertService.delete(userData.getUserId(), id);

            return Texts.of("The alert is deleted.");
        });
    }
}
