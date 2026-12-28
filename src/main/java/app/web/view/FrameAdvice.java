package app.web.view;

import app.notification.service.NotificationCentre;
import app.security.UserData;
import app.user.service.UserService;
import app.web.AmountEditor;
import app.web.DialogForms;
import app.web.mapper.DtoMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.support.RequestContextUtils;

import java.math.BigDecimal;

/**
 * Gives every page the signed-in user, whom the shared frame shows.
 *
 * Limited to the application's own controllers on purpose. Error pages are
 * rendered by Spring Boot's controller, and looking a user up again while
 * reporting that the database is gone would fail a second time.
 */
@ControllerAdvice(basePackages = "app.web.controller")
public class FrameAdvice {

    private final UserService userService;
    private final NotificationCentre notificationCentre;

    @Autowired
    public FrameAdvice(UserService userService, NotificationCentre notificationCentre) {
        this.userService = userService;
        this.notificationCentre = notificationCentre;
    }

    /** Before anything else: in the middle of a payment, the database should not be asked for the language. */
    @ModelAttribute
    public void findLanguage(HttpServletRequest request) {
        RequestContextUtils.getLocale(request);
    }

    @ModelAttribute("me")
    public CurrentUser currentUser(@AuthenticationPrincipal UserData userData) {
        if (userData == null) {
            return null;
        }
        return DtoMapper.toCurrentUser(userService.getById(userData.getUserId()));
    }

    /** How many notifications wait for whoever is signed in. */
    @ModelAttribute("unread")
    public int unread(@AuthenticationPrincipal UserData userData) {
        return userData == null ? 0 : notificationCentre.countUnread(userData.getUserId());
    }

    /** Every amount somebody types is read the same way. */
    @InitBinder
    public void readAmounts(WebDataBinder binder) {
        binder.registerCustomEditor(BigDecimal.class, new AmountEditor());
    }

    /** Pages can always ask for the form to open again. Usually there is none. */
    @ModelAttribute(DialogForms.REJECTED)
    public RejectedForm rejectedForm() {
        return RejectedForm.NONE;
    }
}
