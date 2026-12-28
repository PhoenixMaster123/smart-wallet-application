package app.web.controller;

import app.language.Texts;
import app.pocket.model.Pocket;
import app.pocket.model.PocketMember;
import app.pocket.service.SharedPocketService;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.ContributionRequest;
import app.web.dto.InvitationRequest;
import app.web.view.ViewFormat;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.UUID;

/** Saving in one pocket together. The page is the one of all pockets. */
@Controller
@RequestMapping("/pockets/{id}")
public class SharedPocketController {

    private static final String PAGE = "/pockets";

    private final UserService userService;
    private final SharedPocketService sharedPocketService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public SharedPocketController(UserService userService, SharedPocketService sharedPocketService,
                                  DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.sharedPocketService = sharedPocketService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    /* --------------------------------------------------------- for its owner */

    @PostMapping("/members")
    public String invite(@PathVariable UUID id, @Valid InvitationRequest invitationRequest,
                         BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.submit("invite-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            PocketMember member = sharedPocketService.invite(
                    signedIn(userData), id, invitationRequest.getUsername());

            return Texts.of("%s is invited to %s.", member.getPerson().getUsername(), member.getPocket().getName());
        });
    }

    @DeleteMapping("/members/{memberId}")
    public String remove(@PathVariable UUID id, @PathVariable UUID memberId,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                describeRemoval(sharedPocketService.remove(signedIn(userData), id, memberId)));
    }

    private String describeRemoval(PocketMember member) {

        String person = member.getPerson().getUsername();
        String returned = money(member.getRemaining(), member.getPocket());

        return switch (member.getStatus()) {
            case INVITED -> Texts.of("The invitation to %s is withdrawn.", person);
            case JOINED -> member.hasMoney()
                    ? Texts.of("%s no longer saves with you. %s went back to them.", person, returned)
                    : Texts.of("%s no longer saves with you.", person);
            case LEFT -> Texts.of("%s went back to %s.", returned, person);
        };
    }

    /* -------------------------------------------------------- for the others */

    @PutMapping("/membership")
    public String join(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                       RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            Pocket pocket = sharedPocketService.join(signedIn(userData), id).getPocket();

            return Texts.of("You save for %s with %s now.", pocket.getName(), pocket.getOwner().getUsername());
        });
    }

    @DeleteMapping("/membership")
    public String leave(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                        RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You have left %s.",
                sharedPocketService.leave(signedIn(userData), id).getPocket().getName()));
    }

    @DeleteMapping("/invitation")
    public String decline(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                          RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You declined the invitation to %s.",
                sharedPocketService.decline(signedIn(userData), id).getPocket().getName()));
    }

    @PostMapping("/contributions")
    public String add(@PathVariable UUID id, @Valid ContributionRequest contributionRequest,
                      BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                      RedirectAttributes redirectAttributes) {
        return dialogForms.submit("add-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Pocket pocket = sharedPocketService.add(signedIn(userData), id, contributionRequest);

            return Texts.of("%s added to %s.", money(contributionRequest.getAmount(), pocket), pocket.getName());
        });
    }

    private String money(BigDecimal amount, Pocket pocket) {
        return format.money(amount, pocket.getWallet().getCurrency());
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
