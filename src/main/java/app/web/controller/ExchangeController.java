package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeOrderService;
import app.exchange.service.ExchangeRates;
import app.exchange.service.ExchangeService;
import app.exchange.service.RateAlertService;
import app.exchange.service.RateHistory;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.utils.WalletUtils;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ExchangeRequest;
import app.web.view.WaitingExchange;
import app.web.view.WatchedRate;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/exchange")
public class ExchangeController {

    /** How many days the chart can look back. The bank publishes no more than 90 in one file. */
    private static final List<Integer> LOOK_BACKS = List.of(30, 90);

    private final UserService userService;
    private final WalletService walletService;
    private final ExchangeService exchangeService;
    private final ExchangeRates exchangeRates;
    private final RateHistory rateHistory;
    private final RateAlertService alertService;
    private final ExchangeOrderService orderService;
    private final boolean live;

    /** @param live whether the rates ever change, so that there is something to wait for */
    @Autowired
    public ExchangeController(UserService userService, WalletService walletService,
                              ExchangeService exchangeService, ExchangeRates exchangeRates,
                              RateHistory rateHistory, RateAlertService alertService,
                              ExchangeOrderService orderService,
                              @Value("${exchange.live}") boolean live) {
        this.userService = userService;
        this.walletService = walletService;
        this.exchangeService = exchangeService;
        this.exchangeRates = exchangeRates;
        this.rateHistory = rateHistory;
        this.alertService = alertService;
        this.orderService = orderService;
        this.live = live;
    }

    /**
     * The form, with the rate and fee for what is in the address. The page asks for it
     * again while an amount is typed, so one that is not finished yet is no mistake.
     *
     * @param days how far the chart looks back
     */
    @GetMapping
    public ModelAndView getExchangePage(@Valid @ModelAttribute("asked") ExchangeRequest asked, BindingResult problems,
                                        @RequestParam(required = false) String days,
                                        @AuthenticationPrincipal UserData userData) {
        User user = userService.getById(userData.getUserId());
        List<Wallet> usable = usableWallets(user);

        Wallet from = find(usable, asked.getFrom());
        if (from == null && !usable.isEmpty()) {
            from = usable.get(0);
        }
        Wallet to = find(usable, asked.getTo());
        if (to == null) {
            to = suggestFor(from, usable);
        }

        return getForm(user, ExchangeRequest.builder()
                .from(from == null ? null : from.getId())
                .to(to == null ? null : to.getId())
                .amount(problems.hasFieldErrors("amount") ? null : asked.getAmount())
                .build(), true, days);
    }

    @PostMapping
    public ModelAndView exchange(@Valid ExchangeRequest exchangeRequest, BindingResult bindingResult,
                                 @RequestParam(required = false) String days,
                                 @AuthenticationPrincipal UserData userData) {
        User user = userService.getById(userData.getUserId());

        if (!bindingResult.hasErrors()) {
            try {
                Transaction transaction = exchangeService.exchange(user, exchangeRequest);

                return new ModelAndView("redirect:/transactions/" + transaction.getId());
            } catch (RejectedException e) {
                bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());
            }
        }

        return getForm(user, exchangeRequest, !bindingResult.hasFieldErrors("amount"), days);
    }

    private ModelAndView getForm(User user, ExchangeRequest request, boolean amountIsFine, String days) {
        List<Wallet> usable = usableWallets(user);
        Wallet from = find(usable, request.getFrom());
        Wallet to = find(usable, request.getTo());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("exchange");
        modelAndView.addObject("exchangeRequest", request);
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("fromWallet", from);
        modelAndView.addObject("possible", usable.size() > 1);
        modelAndView.addObject("plan", user.getPlan());
        modelAndView.addObject("canOpen", WalletUtils.isEligibleToUnlockNewWallet(user));
        modelAndView.addObject("ratesDate", exchangeRates.getDate());

        Currency own = usable.isEmpty() ? ExchangeRates.EURO : usable.get(0).getCurrency();
        modelAndView.addObject("own", own);
        modelAndView.addObject("others", exchangeRates.ratesOf(own));

        BigDecimal amount = amountIsFine ? request.getAmount() : null;
        boolean quotable = from != null && to != null && from != to;
        addRates(modelAndView, user, quotable ? from.getCurrency() : null, quotable ? to.getCurrency() : null, days);
        // Without an amount there is still the rate to show
        modelAndView.addObject("quote", !quotable ? null : exchangeService.quote(user.getPlan(),
                amount == null ? BigDecimal.ZERO : amount, from.getCurrency(), to.getCurrency()));
        modelAndView.addObject("ready", quotable && amount != null);
        modelAndView.addObject("tooMuch",
                quotable && amount != null && !walletService.hasSufficientFunds(from, amount));

        return modelAndView;
    }

    /** The page as it was before, with the same wallets and the same chart. */
    static String addressWith(UUID from, UUID to, String days) {
        return UriComponentsBuilder.fromPath("/exchange")
                .queryParamIfPresent("from", Optional.ofNullable(from))
                .queryParamIfPresent("to", Optional.ofNullable(to))
                .queryParamIfPresent("days", Optional.ofNullable(days))
                .toUriString();
    }

    /** What the rate was before, and what is to happen when it gets somewhere. */
    private void addRates(ModelAndView modelAndView, User user, Currency from, Currency to, String days) {
        boolean converted = from != null && !from.equals(to);
        int lookBack = LOOK_BACKS.stream().filter(length -> length.toString().equals(days)).findFirst()
                .orElse(LOOK_BACKS.get(0));

        modelAndView.addObject("lookBacks", LOOK_BACKS);
        modelAndView.addObject("lookBack", lookBack);
        modelAndView.addObject("chart", !converted ? null : rateHistory.getChart(from, to, lookBack).orElse(null));
        modelAndView.addObject("watchable", converted && live);
        modelAndView.addObject("watched", alertService.getAll(user.getId()).stream()
                .map(alert -> new WatchedRate(alert,
                        exchangeRates.rate(alert.getFromCurrency(), alert.getToCurrency())))
                .toList());
        modelAndView.addObject("waiting", orderService.getWaiting(user.getId()).stream()
                .map(order -> new WaitingExchange(order, exchangeRates.rate(
                        order.getFromWallet().getCurrency(), order.getToWallet().getCurrency())))
                .toList());
    }

    private List<Wallet> usableWallets(User user) {
        return user.getWallets().stream().filter(walletService::isActiveWallet).toList();
    }

    private static Wallet find(List<Wallet> wallets, UUID id) {
        return wallets.stream().filter(wallet -> wallet.getId().equals(id)).findFirst().orElse(null);
    }

    /** Another wallet, and one with another currency if there is any. */
    private static Wallet suggestFor(Wallet from, List<Wallet> usable) {
        return usable.stream()
                .filter(wallet -> wallet != from)
                .min(Comparator.comparing(wallet -> wallet.getCurrency().equals(from.getCurrency())))
                .orElse(null);
    }
}
