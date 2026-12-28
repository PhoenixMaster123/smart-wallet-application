package app.web.controller;

import app.language.Texts;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.SharedWalletService;
import app.web.DialogForms;
import app.web.dto.InvitationRequest;
import app.web.dto.SharedWalletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.UUID;

/** Who is in a wallet for two people. Whatever they do with it is the same as with every other wallet. */
@Controller
@RequestMapping("/wallets")
public class SharedWalletController {

    private static final String PAGE = "/wallets";

    private final UserService userService;
    private final SharedWalletService sharedWalletService;
    private final DialogForms dialogForms;

    @Autowired
    public SharedWalletController(UserService userService, SharedWalletService sharedWalletService,
                                  DialogForms dialogForms) {
        this.userService = userService;
        this.sharedWalletService = sharedWalletService;
        this.dialogForms = dialogForms;
    }

    @PostMapping("/shared")
    public String open(@Valid SharedWalletRequest sharedWalletRequest, BindingResult bindingResult,
                       @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("open-shared", bindingResult, redirectAttributes, PAGE, () -> {
            Wallet wallet = sharedWalletService.open(signedIn(userData), sharedWalletRequest);

            return Texts.of("%s is open, and %s is invited.",
                    wallet.getNickname(), wallet.getInvited().getUsername());
        });
    }

    @PostMapping("/{id}/invited")
    public String invite(@PathVariable UUID id, @Valid InvitationRequest invitationRequest,
                         BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.submit("invite-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Wallet wallet = sharedWalletService.invite(signedIn(userData), id, invitationRequest.getUsername());

            return Texts.of("%s is invited to %s.", wallet.getInvited().getUsername(), wallet.getNickname());
        });
    }

    @DeleteMapping("/{id}/invited")
    public String withdraw(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                           RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("The invitation to %s is withdrawn.",
                sharedWalletService.withdraw(signedIn(userData), id).getUsername()));
    }

    @PutMapping("/{id}/membership")
    public String join(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                       RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            Wallet wallet = sharedWalletService.join(signedIn(userData), id);

            return Texts.of("You share %s with %s now.", wallet.getNickname(), wallet.getOwner().getUsername());
        });
    }

    /** @param balance what the page said that stays in it */
    @DeleteMapping("/{id}/membership")
    public String leave(@PathVariable UUID id, @RequestParam(required = false) BigDecimal balance,
                        @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            Wallet wallet = sharedWalletService.leave(signedIn(userData), id, balance);

            return Texts.of(wallet.getOwner() == null ? "%s is closed." : "You have left %s.",
                    wallet.getNickname());
        });
    }

    @DeleteMapping("/{id}/invitation")
    public String decline(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                          RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You declined the invitation to %s.",
                sharedWalletService.decline(signedIn(userData), id).getNickname()));
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
