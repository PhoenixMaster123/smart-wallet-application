package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.security.UserData;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.web.dto.UpgradeRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
@RequestMapping("/subscriptions")
public class SubscriptionController {

    private final UserService userService;
    private final SubscriptionService subscriptionService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public SubscriptionController(UserService userService, SubscriptionService subscriptionService,
                                  ExchangeRates exchangeRates) {
        this.userService = userService;
        this.subscriptionService = subscriptionService;
        this.exchangeRates = exchangeRates;
    }

    @GetMapping
    public ModelAndView getUpgradePage(@AuthenticationPrincipal UserData userData,
                                       @RequestParam(defaultValue = "MONTHLY") SubscriptionPeriod period) {

        User user = userService.getById(userData.getUserId());

        return plansPage(user, UpgradeRequest.builder().period(period).build());
    }

    private ModelAndView plansPage(User user, UpgradeRequest upgradeRequest) {

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("upgrade");
        modelAndView.addObject("user", user);
        modelAndView.addObject("plans", SubscriptionType.values());
        modelAndView.addObject("period", upgradeRequest.getPeriod() == null
                ? SubscriptionPeriod.MONTHLY : upgradeRequest.getPeriod());
        modelAndView.addObject("upgradeRequest", upgradeRequest);
        modelAndView.addObject("rates", exchangeRates);

        return modelAndView;
    }

    @GetMapping("/history")
    public ModelAndView getSubscriptionHistoryPage(@AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("subscription-history");
        modelAndView.addObject("user", user);

        return modelAndView;
    }

    @PostMapping
    public ModelAndView upgradeSubscription(
            @Valid UpgradeRequest upgradeRequest,
            BindingResult bindingResult,
            @AuthenticationPrincipal UserData userData,
            @RequestParam("subscriptionType") SubscriptionType subscriptionType) {

        User user = userService.getById(userData.getUserId());

        if (bindingResult.hasErrors()) {
            return plansPage(user, upgradeRequest);
        }

        try {
            requireShownPrice(user, upgradeRequest, subscriptionType);
            Transaction transaction = subscriptionService.upgrade(user, upgradeRequest, subscriptionType);

            return new ModelAndView("redirect:/transactions/" + transaction.getId());
        } catch (RejectedException e) {
            bindingResult.rejectValue(e.getField(), "rejected", e.getMessage());

            return plansPage(user, upgradeRequest);
        }
    }

    private void requireShownPrice(User user, UpgradeRequest upgradeRequest, SubscriptionType plan) {

        if (plan.priceFor(upgradeRequest.getPeriod()).signum() == 0) {
            return;
        }

        user.getWallets().stream()
                .filter(wallet -> wallet.getId().equals(upgradeRequest.getWalletId()))
                .forEach(wallet -> exchangeRates.requireShown(
                        upgradeRequest.getRatesDate(), ExchangeRates.EURO, wallet.getCurrency(), "walletId"));
    }
}
