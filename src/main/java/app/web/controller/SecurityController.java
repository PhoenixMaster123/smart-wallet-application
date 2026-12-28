package app.web.controller;

import app.language.Texts;
import app.security.Sessions;
import app.security.UserData;
import app.twostep.model.AuthenticatorKey;
import app.twostep.service.TwoStepService;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.CodeRequest;
import app.web.dto.ConfirmRequest;
import app.web.dto.PasswordRequest;
import app.web.view.QrCode;
import app.web.view.ViewFormat;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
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
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** What keeps others out of an account: the password, and the second step of the login. */
@Controller
@RequestMapping("/security")
public class SecurityController {

    private static final String PAGE = "/security";
    private static final String SET_UP_PAGE = "/security/two-step";

    /** In the session: a key that is on its way into somebody's app, but not in use yet. */
    private static final String NEW_KEY = "newAuthenticatorKey";

    /** For the next page only, because nobody can read them later. */
    private static final String RECOVERY_CODES = "recoveryCodes";

    private final UserService userService;
    private final TwoStepService twoStepService;
    private final Sessions sessions;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public SecurityController(UserService userService, TwoStepService twoStepService, Sessions sessions,
                              DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.twoStepService = twoStepService;
        this.sessions = sessions;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getSecurityPage(@AuthenticationPrincipal UserData userData, HttpSession session) {

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("security");
        modelAndView.addObject("twoStep", twoStepService.find(userData.getUserId()).orElse(null));
        modelAndView.addObject("devices", sessions.getAll(userData.getUserId(), session.getId()));

        return modelAndView;
    }

    @DeleteMapping("/devices/{id}")
    public String logOut(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                Texts.of("You are logged out in %s.",
                        format.text(sessions.end(userData.getUserId(), id).getLabel())));
    }

    @DeleteMapping("/devices")
    public String logOutElsewhere(@AuthenticationPrincipal UserData userData, HttpSession session,
                                  RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            sessions.endOthers(userData.getUserId(), session.getId());

            return Texts.of("You are logged out everywhere but here.");
        });
    }

    @PutMapping("/password")
    public String changePassword(@Valid PasswordRequest passwordRequest, BindingResult bindingResult,
                                 @AuthenticationPrincipal UserData userData, HttpServletRequest request,
                                 RedirectAttributes redirectAttributes) {
        return dialogForms.submit("password", bindingResult, redirectAttributes, PAGE, () -> {
            userService.changePassword(userData.getUserId(), passwordRequest);
            // The new ID shuts out whoever has a copy of the cookie of this session
            sessions.endOthers(userData.getUserId(), request.changeSessionId());

            return Texts.of("Your password is changed. You are logged out everywhere else.");
        });
    }

    @PostMapping("/two-step")
    public String beginSetUp(@Valid ConfirmRequest confirmRequest, BindingResult bindingResult,
                             @AuthenticationPrincipal UserData userData, HttpSession session,
                             RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("set-up", bindingResult, redirectAttributes, PAGE, () -> {
            session.setAttribute(NEW_KEY,
                    twoStepService.createKey(userData.getUserId(), confirmRequest.getPassword()));

            return SET_UP_PAGE;
        });
    }

    @GetMapping("/two-step")
    public ModelAndView getSetUpPage(@AuthenticationPrincipal UserData userData,
                                     @SessionAttribute(name = NEW_KEY, required = false) AuthenticatorKey newKey) {

        if (newKey == null || twoStepService.isOn(userData.getUserId())) {
            return new ModelAndView("redirect:" + PAGE);
        }

        String link = newKey.linkFor(userData.getUsername());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("two-step");
        modelAndView.addObject("key", newKey.text());
        modelAndView.addObject("link", link);
        modelAndView.addObject("qrCode", QrCode.of(link));

        return modelAndView;
    }

    @PatchMapping("/two-step")
    public String turnOn(@Valid CodeRequest codeRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, HttpSession session,
                         @SessionAttribute(name = NEW_KEY, required = false) AuthenticatorKey newKey,
                         RedirectAttributes redirectAttributes) {
        if (newKey == null) {
            // Done in another tab
            return "redirect:" + PAGE;
        }
        // Turned on in another browser: then only the first page can say so
        String page = twoStepService.isOn(userData.getUserId()) ? PAGE : SET_UP_PAGE;

        return dialogForms.submitAndLeave("two-step", bindingResult, redirectAttributes, page, () -> {
            redirectAttributes.addFlashAttribute(RECOVERY_CODES,
                    twoStepService.turnOn(userData.getUserId(), newKey, codeRequest.getCode()));
            session.removeAttribute(NEW_KEY);

            return PAGE;
        });
    }

    @PutMapping("/two-step/recovery-codes")
    public String renewRecoveryCodes(@Valid ConfirmRequest confirmRequest, BindingResult bindingResult,
                                     @AuthenticationPrincipal UserData userData,
                                     RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("recovery-codes", bindingResult, redirectAttributes, PAGE, () -> {
            redirectAttributes.addFlashAttribute(RECOVERY_CODES,
                    twoStepService.renewRecoveryCodes(userData.getUserId(), confirmRequest.getPassword()));

            return PAGE;
        });
    }

    @DeleteMapping("/two-step")
    public String turnOff(@Valid ConfirmRequest confirmRequest, BindingResult bindingResult,
                          @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("turn-off", bindingResult, redirectAttributes, PAGE, () -> {
            twoStepService.turnOff(userData.getUserId(), confirmRequest.getPassword());

            return Texts.of("Two-step login is off.");
        });
    }
}
