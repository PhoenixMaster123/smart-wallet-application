package app.web.view;

import app.security.UserData;
import app.user.service.UserService;
import app.web.mapper.DtoMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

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

    @Autowired
    public FrameAdvice(UserService userService) {
        this.userService = userService;
    }

    @ModelAttribute("me")
    public CurrentUser currentUser(@AuthenticationPrincipal UserData userData) {
        if (userData == null) {
            return null;
        }
        return DtoMapper.toCurrentUser(userService.getById(userData.getUserId()));
    }
}
