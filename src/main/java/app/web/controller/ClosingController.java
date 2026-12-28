package app.web.controller;

import app.security.Sessions;
import app.security.UserData;
import app.user.model.User;
import app.user.service.AccountClosingService;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.ConfirmRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Where somebody leaves for good. */
@Controller
@RequestMapping("/close-account")
public class ClosingController {

    private static final String PAGE = "/close-account";

    private final UserService userService;
    private final AccountClosingService closingService;
    private final Sessions sessions;
    private final DialogForms dialogForms;

    @Autowired
    public ClosingController(UserService userService, AccountClosingService closingService, Sessions sessions,
                             DialogForms dialogForms) {
        this.userService = userService;
        this.closingService = closingService;
        this.sessions = sessions;
        this.dialogForms = dialogForms;
    }

    @GetMapping
    public ModelAndView getClosingPage(@AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("close-account");
        modelAndView.addObject("user", user);
        modelAndView.addObject("left", closingService.getLeftToDo(user));

        return modelAndView;
    }

    @PostMapping
    public String close(@Valid ConfirmRequest confirmRequest, BindingResult bindingResult, Authentication login,
                        @AuthenticationPrincipal UserData userData, HttpServletRequest request,
                        HttpServletResponse response, RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("close", bindingResult, redirectAttributes, PAGE, () -> {
            closingService.close(userService.getById(userData.getUserId()), confirmRequest.getPassword());
            sessions.end(userData.getUserId());
            new SecurityContextLogoutHandler().logout(request, response, login);
            // The login page says it, because its language is the one of the browser again
            redirectAttributes.addFlashAttribute("closed", true);

            return "/login";
        });
    }
}
