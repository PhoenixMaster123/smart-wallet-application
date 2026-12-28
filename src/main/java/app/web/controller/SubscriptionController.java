package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.language.Texts;
import app.security.UserData;
import app.subscription.model.Subscription;
import app.subscription.model.SubscriptionPeriod;
import app.subscription.model.SubscriptionType;
import app.subscription.service.PlanRenewalService;
import app.subscription.service.SubscriptionService;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.UpgradeRequest;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/subscriptions")
public class SubscriptionController {

    private final UserService userService;
    private final SubscriptionService subscriptionService;
    private final PlanRenewalService renewalService;
    private final ExchangeRates exchangeRates;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public SubscriptionController(UserService userService, SubscriptionService subscriptionService,
                                  PlanRenewalService renewalService, ExchangeRates exchangeRates,
                                  DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.subscriptionService = subscriptionService;
        this.renewalService = renewalService;
        this.exchangeRates = exchangeRates;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getUpgradePage(@AuthenticationPrincipal UserData userData,
                                       @RequestParam(required = false) SubscriptionPeriod period) {

        User user = userService.getById(userData.getUserId());
        Subscription plan = user.getSubscriptions().get(0);
        SubscriptionPeriod own = plan.isFree() ? SubscriptionPeriod.MONTHLY : plan.getPeriod();

        return plansPage(user, UpgradeRequest.builder().period(period == null ? own : period).build());
    }

    private ModelAndView plansPage(User user, UpgradeRequest upgradeRequest) {

        Subscription plan = user.getSubscriptions().get(0);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("upgrade");
        modelAndView.addObject("user", user);
        modelAndView.addObject("nextPayment", plan.isFree() ? null : renewalService.getNextPayment(plan));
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
            bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());

            return plansPage(user, upgradeRequest);
        }
    }

    /** Costs nothing, so there is no wallet to choose and no payment to show. */
    @PostMapping(params = "subscriptionType=DEFAULT")
    public String switchToFreePlan(@AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, "/subscriptions", () -> Texts.of("You have the %s plan now.",
                subscriptionService.switchToFree(userService.getById(userData.getUserId()))
                        .getType().getDisplayName()));
    }

    @PutMapping("/renewal")
    public String setRenewal(@RequestParam boolean on, @AuthenticationPrincipal UserData userData,
                             RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, "/subscriptions", () -> {
            Subscription plan = renewalService.setRenewal(userService.getById(userData.getUserId()), on);

            return Texts.of(on ? "Your %s plan is paid again on %s."
                    : "Your %s plan is not paid again. You keep it until %s.",
                    plan.getType().getDisplayName(), format.date(plan.getExpiryOn()));
        });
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
