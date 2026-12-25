package app.web.controller;

import app.notification.model.Notification;
import app.notification.service.NotificationCentre;
import app.security.UserData;
import app.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/notifications")
public class NotificationController {

    private static final String BACK = "redirect:/notifications";

    private final UserService userService;
    private final NotificationCentre notificationCentre;

    @Autowired
    public NotificationController(UserService userService, NotificationCentre notificationCentre) {
        this.userService = userService;
        this.notificationCentre = notificationCentre;
    }

    @GetMapping
    public ModelAndView getNotificationPage(@AuthenticationPrincipal UserData userData) {
        Map<LocalDate, List<Notification>> days = notificationCentre.getLatest(userData.getUserId()).stream()
                .collect(Collectors.groupingBy(
                        notification -> notification.getCreatedOn().toLocalDate(),
                        LinkedHashMap::new, Collectors.toList()));

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("notifications");
        modelAndView.addObject("days", days);
        modelAndView.addObject("user", userService.getById(userData.getUserId()));

        return modelAndView;
    }

    /** Shows what a notification is about. It has been read by then. */
    @GetMapping("/{id}")
    public String open(@PathVariable UUID id, @AuthenticationPrincipal UserData userData) {
        return "redirect:" + notificationCentre.markAsRead(userData.getUserId(), id).getLink();
    }

    @PatchMapping("/{id}/read")
    public String markAsRead(@PathVariable UUID id, @AuthenticationPrincipal UserData userData) {
        notificationCentre.markAsRead(userData.getUserId(), id);

        return BACK;
    }

    @PatchMapping("/read")
    public String markAllAsRead(@AuthenticationPrincipal UserData userData) {
        notificationCentre.markAllAsRead(userData.getUserId());

        return BACK;
    }
}
