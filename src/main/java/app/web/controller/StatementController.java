package app.web.controller;

import app.analytics.model.MonthlyStatement;
import app.analytics.service.StatementService;
import app.language.Texts;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.mapper.DtoMapper;
import app.web.view.ViewFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/** One month of a wallet as a page that can be printed. */
@Controller
@RequestMapping("/wallets/{id}/statement")
public class StatementController {

    private final UserService userService;
    private final StatementService statementService;
    private final ViewFormat format;

    @Autowired
    public StatementController(UserService userService, StatementService statementService, ViewFormat format) {
        this.userService = userService;
        this.statementService = statementService;
        this.format = format;
    }

    /** @param month such as 2026-12. Anything that is no month falls back to this one. */
    @GetMapping
    public ModelAndView getStatement(@PathVariable UUID id, @RequestParam(defaultValue = "") String month,
                                     @AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());
        MonthlyStatement statement = statementService.getFor(user, id, monthOf(month));

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("statement");
        modelAndView.addObject("statement", statement);
        modelAndView.addObject("rows", statement.movements().stream()
                .map(movement -> DtoMapper.toMovement(movement, user.getUsername())).toList());
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("now", LocalDateTime.now());
        modelAndView.addObject("tabTitle", Texts.of("Statement, %s, %s",
                statement.wallet().getNickname(), format.month(statement.month())));

        return modelAndView;
    }

    private static YearMonth monthOf(String text) {
        try {
            return YearMonth.parse(text);
        } catch (DateTimeParseException e) {
            return YearMonth.now();
        }
    }
}
