package app.web.controller;

import app.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Controller
@RequestMapping("/reports")
public class ReportsController {

    private final UserService userService;

    @Autowired
    public ReportsController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ModelAndView getReportsPage() {
        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("reports");
        modelAndView.addObject("users", userService.getAll());

        return modelAndView;
    }
}
