package app.web.controller;

import app.card.model.CardStatus;
import app.card.service.CardService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.PocketRequest;
import app.web.dto.TopUpRequest;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/pockets")
public class PocketController {

    private static final String PAGE = "/pockets";

    private final UserService userService;
    private final PocketService pocketService;
    private final CardService cardService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public PocketController(UserService userService, PocketService pocketService, CardService cardService,
                            DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.pocketService = pocketService;
        this.cardService = cardService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getPocketsPage(@AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);
        List<Pocket> pockets = pocketService.getAll(user.getId());
        LocalDate today = LocalDate.now();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("pockets");
        modelAndView.addObject("pockets", pockets);
        modelAndView.addObject("total", pocketService.totalInEuro(pockets));
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("walletsWithCard", cardService.getAll(user.getId()).stream()
                .filter(card -> card.getStatus() != CardStatus.USED)
                .map(card -> card.getWallet().getId()).collect(Collectors.toSet()));
        modelAndView.addObject("today", today);
        modelAndView.addObject("tomorrow", today.plusDays(1));

        return modelAndView;
    }

    @PostMapping
    public String create(@Valid PocketRequest pocketRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("new-pocket", bindingResult, redirectAttributes, PAGE, () ->
                "%s is ready. Move some money into it.".formatted(
                        pocketService.create(signedIn(userData), pocketRequest).getName()));
    }

    @PutMapping("/{id}")
    public String edit(@PathVariable UUID id, @Valid PocketRequest pocketRequest, BindingResult bindingResult,
                       @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("edit-" + id, bindingResult, redirectAttributes, PAGE, () ->
                "%s is saved.".formatted(pocketService.edit(signedIn(userData), id, pocketRequest).getName()));
    }

    @PostMapping("/{id}/deposits")
    public String moveIn(@PathVariable UUID id, @Valid TopUpRequest topUpRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("in-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Pocket pocket = pocketService.moveIn(signedIn(userData), id, topUpRequest.getAmount());

            return "%s moved to %s.".formatted(money(topUpRequest.getAmount(), pocket), pocket.getName());
        });
    }

    @PostMapping("/{id}/withdrawals")
    public String takeOut(@PathVariable UUID id, @Valid TopUpRequest topUpRequest, BindingResult bindingResult,
                          @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("out-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Pocket pocket = pocketService.takeOut(signedIn(userData), id, topUpRequest.getAmount());

            return "%s moved back to %s.".formatted(
                    money(topUpRequest.getAmount(), pocket), pocket.getWallet().getNickname());
        });
    }

    @PatchMapping("/{id}/round-ups")
    public String setRoundUps(@PathVariable UUID id, @RequestParam boolean on,
                              @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            Pocket pocket = pocketService.setRoundUps(signedIn(userData), id, on);
            String wallet = pocket.getWallet().getNickname();

            return on ? "Card payments from %s are now rounded up into %s.".formatted(wallet, pocket.getName())
                    : "Card payments from %s are no longer rounded up.".formatted(wallet);
        });
    }

    @DeleteMapping("/{id}")
    public String close(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                        RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            Pocket pocket = pocketService.close(signedIn(userData), id);
            String closed = "%s is closed.".formatted(pocket.getName());

            return pocket.getBalance().signum() == 0 ? closed : "%s %s went back to %s.".formatted(
                    closed, money(pocket.getBalance(), pocket), pocket.getWallet().getNickname());
        });
    }

    private String money(BigDecimal amount, Pocket pocket) {
        return format.money(amount, pocket.getWallet().getCurrency());
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
