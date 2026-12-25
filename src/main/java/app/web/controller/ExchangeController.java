package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.exchange.service.ExchangeService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.user.model.User;
import app.user.service.UserService;
import app.utils.WalletUtils;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.ExchangeRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/exchange")
public class ExchangeController {

    private final UserService userService;
    private final WalletService walletService;
    private final ExchangeService exchangeService;
    private final ExchangeRates exchangeRates;

    @Autowired
    public ExchangeController(UserService userService, WalletService walletService,
                              ExchangeService exchangeService, ExchangeRates exchangeRates) {
        this.userService = userService;
        this.walletService = walletService;
        this.exchangeService = exchangeService;
        this.exchangeRates = exchangeRates;
    }

    /**
     * The form, with the rate and fee for what is in the address. The page asks for it
     * again while an amount is typed, so one that is not finished yet is no mistake.
     */
    @GetMapping
    public ModelAndView getExchangePage(@Valid @ModelAttribute("asked") ExchangeRequest asked, BindingResult problems,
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
                .build(), true);
    }

    @PostMapping
    public ModelAndView exchange(@Valid ExchangeRequest exchangeRequest, BindingResult bindingResult,
                                 @AuthenticationPrincipal UserData userData) {
        User user = userService.getById(userData.getUserId());

        if (!bindingResult.hasErrors()) {
            try {
                Transaction transaction = exchangeService.exchange(user, exchangeRequest);

                return new ModelAndView("redirect:/transactions/" + transaction.getId());
            } catch (RejectedException e) {
                bindingResult.rejectValue(e.getField(), "rejected", e.getMessage());
            }
        }

        return getForm(user, exchangeRequest, !bindingResult.hasFieldErrors("amount"));
    }

    private ModelAndView getForm(User user, ExchangeRequest request, boolean amountIsFine) {
        List<Wallet> usable = usableWallets(user);
        Wallet from = find(usable, request.getFrom());
        Wallet to = find(usable, request.getTo());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("exchange");
        modelAndView.addObject("exchangeRequest", request);
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("possible", usable.size() > 1);
        modelAndView.addObject("plan", user.getPlan());
        modelAndView.addObject("canOpen", WalletUtils.isEligibleToUnlockNewWallet(user));
        modelAndView.addObject("ratesDate", exchangeRates.getDate());

        BigDecimal amount = amountIsFine ? request.getAmount() : null;
        boolean quotable = from != null && to != null && from != to;
        // Without an amount there is still the rate to show
        modelAndView.addObject("quote", !quotable ? null : exchangeService.quote(user.getPlan(),
                amount == null ? BigDecimal.ZERO : amount, from.getCurrency(), to.getCurrency()));
        modelAndView.addObject("ready", quotable && amount != null);
        modelAndView.addObject("tooMuch",
                quotable && amount != null && !walletService.hasSufficientFunds(from, amount));

        return modelAndView;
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
