package app.web.controller;

import app.budget.model.Budget;
import app.budget.model.BudgetProgress;
import app.budget.service.BudgetService;
import app.exchange.service.ExchangeRates;
import app.security.UserData;
import app.transaction.model.TransactionCategory;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.BudgetRequest;
import app.web.dto.TopUpRequest;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/budgets")
public class BudgetController {

    private static final String PAGE = "/budgets";

    private final UserService userService;
    private final BudgetService budgetService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public BudgetController(UserService userService, BudgetService budgetService, DialogForms dialogForms,
                            ViewFormat format) {
        this.userService = userService;
        this.budgetService = budgetService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getBudgetsPage(@AuthenticationPrincipal UserData userData) {
        List<BudgetProgress> budgets = budgetService.getProgress(userData.getUserId());
        Set<TransactionCategory> taken = budgets.stream().map(BudgetProgress::category)
                .filter(Objects::nonNull).collect(Collectors.toSet());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("budgets");
        modelAndView.addObject("budgets", budgets);
        modelAndView.addObject("month", LocalDate.now().getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        modelAndView.addObject("everythingIsFree", budgets.size() == taken.size());
        modelAndView.addObject("categories", Arrays.stream(TransactionCategory.values())
                .filter(category -> category.isSpending() && !taken.contains(category)).toList());

        return modelAndView;
    }

    @PostMapping
    public String create(@Valid BudgetRequest budgetRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("new-budget", bindingResult, redirectAttributes, PAGE, () ->
                describe(budgetService.create(signedIn(userData), budgetRequest)));
    }

    @PutMapping("/{id}")
    public String change(@PathVariable UUID id, @Valid TopUpRequest limitRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("edit-" + id, bindingResult, redirectAttributes, PAGE, () ->
                describe(budgetService.change(signedIn(userData), id, limitRequest.getAmount())));
    }

    @DeleteMapping("/{id}")
    public String remove(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> "The budget for %s is removed."
                .formatted(nameOf(budgetService.remove(signedIn(userData), id))));
    }

    private String describe(Budget budget) {
        return "Your budget for %s is %s a month.".formatted(
                nameOf(budget), format.money(budget.getAmount(), ExchangeRates.EURO));
    }

    private static String nameOf(Budget budget) {
        return budget.getCategory() == null
                ? "everything" : budget.getCategory().getLabel().toLowerCase(Locale.ENGLISH);
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
