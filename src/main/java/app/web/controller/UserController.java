package app.web.controller;

import app.exception.RejectedException;
import app.language.Language;
import app.security.Sessions;
import app.user.model.User;
import app.user.service.UserService;
import app.web.dto.EditProfileRequest;
import app.web.mapper.DtoMapper;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/users")
public class UserController {

    private final UserService userService;
    private final Sessions sessions;

    @Autowired
    public UserController(UserService userService, Sessions sessions) {
        this.userService = userService;
        this.sessions = sessions;
    }

    /** A field left empty is a value left out, not a name that is too short. */
    @InitBinder("editProfileRequest")
    public void leaveOutEmptyFields(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
    }

    @GetMapping("/{id}/profile")
    @PreAuthorize("#id == principal.userId or hasRole('ADMIN')")
    public ModelAndView getProfilePage(@PathVariable UUID id) {

        User user = userService.getById(id);
        EditProfileRequest editProfileRequest = DtoMapper.fromUser(user);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("profile-menu");
        modelAndView.addObject("editProfileRequest", editProfileRequest);
        modelAndView.addObject("languages", Language.values());
        modelAndView.addObject("user", user);

        return modelAndView;
    }

    @GetMapping()
    @PreAuthorize("hasRole('ADMIN')")
    public ModelAndView getAllUsersPage() {

        List<User> users = userService.getAll();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("users");
        modelAndView.addObject("users", users);

        return modelAndView;
    }

    @PutMapping("/{id}/profile")
    @PreAuthorize("#id == principal.userId or hasRole('ADMIN')")
    public ModelAndView updateProfile(@Valid EditProfileRequest editProfileRequest,
                                      BindingResult bindingResult, @PathVariable UUID id) {

        if (!bindingResult.hasErrors()) {
            try {
                userService.updateProfile(editProfileRequest, id);

                return new ModelAndView("redirect:/home");
            } catch (RejectedException e) {
                bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());
            }
        }

        User user = userService.getById(id);
        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("profile-menu");
        modelAndView.addObject("languages", Language.values());
        modelAndView.addObject("user", user);

        return modelAndView;
    }

    // Nobody can lock themselves out, so there is always somebody left who can let the others in
    @PatchMapping("/{userId}/status")
    @PreAuthorize("hasRole('ADMIN') and #userId != principal.userId")
    public String switchUserStatus(@PathVariable UUID userId) {

        userService.switchStatus(userId);
        sessions.end(userId);

        return "redirect:/users";
    }

    @PatchMapping("/{userId}/role")
    @PreAuthorize("hasRole('ADMIN') and #userId != principal.userId")
    public String switchUserRole(@PathVariable UUID userId) {

        userService.switchRole(userId);
        // What somebody may do is decided when they log in
        sessions.end(userId);

        return "redirect:/users";
    }
}
