package app.web.controller;

import app.exception.RejectedException;
import app.exchange.model.RateAlert;
import app.exchange.service.RateAlertService;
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
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Optional;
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

        return dialogForms.submit("rate-alert", bindingResult, redirectAttributes, pageWith(from, to, days), () -> {
            if (from == null || to == null) {
                throw new RejectedException("Choose two wallets first.");
            }
            User user = userService.getById(userData.getUserId());
            RateAlert alert = alertService.create(user, walletService.getOwn(user, from).getCurrency(),
                    walletService.getOwn(user, to).getCurrency(), rateAlertRequest.getRate());

            return "You will be told when %s.".formatted(
                    format.exactRate(alert.getTarget(), alert.getFromCurrency(), alert.getToCurrency()));
        });
    }

    @DeleteMapping("/{id}")
    public String delete(@PathVariable UUID id, @RequestParam(required = false) UUID from,
                         @RequestParam(required = false) UUID to, @RequestParam(required = false) String days,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, pageWith(from, to, days), () -> {
            alertService.delete(userData.getUserId(), id);

            return "The alert is deleted.";
        });
    }

    /** The page as it was before, with the same wallets and the same chart. */
    private static String pageWith(UUID from, UUID to, String days) {
        return UriComponentsBuilder.fromPath("/exchange")
                .queryParamIfPresent("from", Optional.ofNullable(from))
                .queryParamIfPresent("to", Optional.ofNullable(to))
                .queryParamIfPresent("days", Optional.ofNullable(days))
                .toUriString();
    }
}
