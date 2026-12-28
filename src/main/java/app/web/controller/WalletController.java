package app.web.controller;

import app.exchange.service.ExchangeRates;
import app.language.Texts;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.security.UserData;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.utils.WalletUtils;
import app.wallet.model.Wallet;
import app.wallet.service.SharedWalletService;
import app.wallet.service.WalletService;
import app.web.DialogForms;
import app.web.dto.TopUpRequest;
import app.web.dto.WalletRequest;
import app.web.mapper.DtoMapper;
import app.web.view.Movement;
import app.web.view.RecentPeople;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/wallets")
public class WalletController {

    private static final String PAGE = "/wallets";

    private static final int LATEST_PER_WALLET = 3;

    private final UserService userService;
    private final WalletService walletService;
    private final SharedWalletService sharedWalletService;
    private final PocketService pocketService;
    private final TransactionService transactionService;
    private final ExchangeRates exchangeRates;
    private final RecentPeople recentPeople;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public WalletController(UserService userService, WalletService walletService,
                            SharedWalletService sharedWalletService, PocketService pocketService,
                            TransactionService transactionService, ExchangeRates exchangeRates,
                            RecentPeople recentPeople, DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.walletService = walletService;
        this.sharedWalletService = sharedWalletService;
        this.pocketService = pocketService;
        this.transactionService = transactionService;
        this.exchangeRates = exchangeRates;
        this.recentPeople = recentPeople;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getWalletPage(@AuthenticationPrincipal UserData userData) {
        User user = userService.getById(userData.getUserId());

        Map<UUID, List<Movement>> latest = new HashMap<>();
        for (Wallet wallet : user.getWallets()) {
            latest.put(wallet.getId(),
                    transactionService.getLatestByWallet(user.getId(), wallet.getId(), LATEST_PER_WALLET).stream()
                            .map(transaction -> DtoMapper.toMovement(transaction, user.getUsername()))
                            .toList());
        }

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("wallets");
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("ownWallets", user.getOwnWallets().size());
        modelAndView.addObject("latest", latest);
        modelAndView.addObject("inPockets", pocketService.getAll(user.getId()).stream()
                .collect(Collectors.toMap(pocket -> pocket.getWallet().getId(), Pocket::getBalance,
                        BigDecimal::add)));
        modelAndView.addObject("plan", user.getPlan());
        modelAndView.addObject("currencies", exchangeRates.getCurrencies());
        modelAndView.addObject("canExchange",
                user.getWallets().stream().filter(walletService::isActiveWallet).count() > 1);
        modelAndView.addObject("canOpen", WalletUtils.isEligibleToUnlockNewWallet(user));
        modelAndView.addObject("invitations", sharedWalletService.getInvitations(user.getId()));
        modelAndView.addObject("suggestions", recentPeople.around(user));
        user.getWallets().stream().filter(Wallet::isShared).findFirst().ifPresent(shared -> modelAndView
                .addObject("shared", shared)
                .addObject("invited", sharedWalletService.getInvited(shared.getId()).orElse(null)));

        return modelAndView;
    }

    @PostMapping
    public String open(@Valid WalletRequest walletRequest, BindingResult bindingResult,
                       @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("open-wallet", bindingResult, redirectAttributes, PAGE, () ->
                Texts.of("%s is open.",
                        walletService.open(signedIn(userData), walletRequest.getNickname().strip(),
                                walletRequest.getCurrency() == null ? ExchangeRates.EURO : walletRequest.getCurrency())
                                .getNickname()));
    }

    @PostMapping("/{id}/top-ups")
    public String topUp(@PathVariable UUID id, @Valid TopUpRequest topUpRequest, BindingResult bindingResult,
                        @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("add-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Wallet wallet = walletService.topUp(signedIn(userData), id, topUpRequest.getAmount());

            return Texts.of("%s added to %s.",
                    format.money(topUpRequest.getAmount(), wallet.getCurrency()), wallet.getNickname());
        });
    }

    @PutMapping("/{id}/nickname")
    public String rename(@PathVariable UUID id, @Valid WalletRequest walletRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("rename-" + id, bindingResult, redirectAttributes, PAGE, () ->
                Texts.of("The wallet is now called %s.",
                        walletService.rename(signedIn(userData), id, walletRequest.getNickname().strip())
                                .getNickname()));
    }

    @PatchMapping("/{id}/frozen")
    public String setFrozen(@PathVariable UUID id, @RequestParam boolean frozen,
                            @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                Texts.of(frozen ? "%s is frozen. It cannot send or receive money." : "%s can be used again.",
                        walletService.setFrozen(signedIn(userData), id, frozen).getNickname()));
    }

    @PatchMapping("/{id}/main")
    public String makeMain(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                           RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                Texts.of("%s is your main wallet now. Money sent to you arrives there, "
                        + "unless you have a wallet in its currency.",
                        walletService.makeMain(signedIn(userData), id).getNickname()));
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
