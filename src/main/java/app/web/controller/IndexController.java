package app.web.controller;

import app.analytics.service.AnalyticsService;
import app.budget.service.BudgetService;
import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.language.Texts;
import app.pocket.service.PocketService;
import app.request.model.RequestEntry;
import app.request.service.PaymentRequestService;
import app.security.CodeLogin;
import app.security.LoginProblem;
import app.security.PendingLogin;
import app.security.UserData;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.web.dto.LoginRequest;
import app.web.dto.RegisterRequest;
import app.web.mapper.DtoMapper;
import app.web.view.RecentPeople;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.Map;

@Controller
public class IndexController {

    private static final int SUMMARY_DAYS = 30;

    private static final int LATEST_TRANSACTIONS = 6;

    private static final int BUDGETS_SHOWN = 3;

    private static final String REDIRECT_HOME = "redirect:/home";

    private final UserService userService;

    private final TransactionService transactionService;

    private final AnalyticsService analyticsService;

    private final ExchangeRates exchangeRates;

    private final PocketService pocketService;

    private final PaymentRequestService requestService;

    private final BudgetService budgetService;

    private final RecentPeople recentPeople;

    @Autowired
    public IndexController(UserService userService, TransactionService transactionService,
                           AnalyticsService analyticsService, ExchangeRates exchangeRates,
                           PocketService pocketService, PaymentRequestService requestService,
                           BudgetService budgetService, RecentPeople recentPeople) {
        this.userService = userService;
        this.transactionService = transactionService;
        this.analyticsService = analyticsService;
        this.exchangeRates = exchangeRates;
        this.pocketService = pocketService;
        this.requestService = requestService;
        this.budgetService = budgetService;
        this.recentPeople = recentPeople;
    }

    /** Phone keyboards like to add a space after a word. In a password it counts, as it does when logging in. */
    @InitBinder("registerRequest")
    public void trimUsername(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, "username", new StringTrimmerEditor(false));
    }

    @GetMapping("/")
    public String getIndexPage() {
        return "index";
    }

    @GetMapping("/login")
    public ModelAndView getLoginPage(@AuthenticationPrincipal UserData userData,
                                     @RequestParam Map<String, String> parameters) {

        if (userData != null) {
            return new ModelAndView(REDIRECT_HOME);
        }

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("login");
        modelAndView.addObject("loginRequest", new LoginRequest());
        modelAndView.addObject("problem", LoginProblem.at("/login", parameters.keySet()).orElse(null));

        return modelAndView;
    }

    /** Asks for the code of somebody who has just entered the right password. */
    @GetMapping(CodeLogin.PAGE)
    public ModelAndView getCodePage(
            @SessionAttribute(name = PendingLogin.ATTRIBUTE, required = false) PendingLogin pendingLogin,
            @RequestParam Map<String, String> parameters) {

        if (pendingLogin == null) {
            return new ModelAndView("redirect:/login");
        }

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("login-code");
        modelAndView.addObject("problem", LoginProblem.at(CodeLogin.PAGE, parameters.keySet()).orElse(null));

        return modelAndView;
    }

    /////////////////////////// We don't need this anymore because Spring Security is doing it /////////////////////////
//    @PostMapping("/login")
//    public ModelAndView login(@Valid LoginRequest loginRequest, BindingResult bindingResult, HttpSession session) {
//
//        if (bindingResult.hasErrors()) {
//            return new ModelAndView("login");
//        }
//
//        User user = userService.login(loginRequest);
//        session.setAttribute("userId", user.getId());
//
//        return new ModelAndView("redirect:/home");
//    }

    @GetMapping("/register")
    public ModelAndView getRegisterPage(@AuthenticationPrincipal UserData userData,
                                        @RequestParam Map<String, String> parameters) {

        if (userData != null) {
            return new ModelAndView(REDIRECT_HOME);
        }

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("register");
        modelAndView.addObject("registerRequest", new RegisterRequest());
        modelAndView.addObject("problem", LoginProblem.at("/register", parameters.keySet()).orElse(null));

        return modelAndView;
    }

    @PostMapping("/register")
    public ModelAndView register(@Valid RegisterRequest registerRequest, BindingResult bindingResult,
                                 RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            return new ModelAndView("register");
        }

        try {
            userService.register(registerRequest);
        } catch (RejectedException e) {
            bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());

            return new ModelAndView("register");
        }

        redirectAttributes.addFlashAttribute("successfulRegistration",
                Texts.of("Your account is ready. Log in to start."));

        return new ModelAndView("redirect:/login");
    }

    @GetMapping("/home")
    public ModelAndView getHomePage(@AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("home");
        modelAndView.addObject("user", user);
        modelAndView.addObject("primaryWallet", user.getMainWallet());
        modelAndView.addObject("balance", user.getWallets().stream()
                .map(wallet -> exchangeRates.inEuro(wallet.getBalance(), wallet.getCurrency()))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        user.getWallets().stream().filter(Wallet::hasMoney).forEach(wallet -> wallet.getOther(user.getId())
                .ifPresent(other -> modelAndView.addObject("sharedWith", other.getUsername()).addObject(
                        "sharedBalance", exchangeRates.inEuro(wallet.getBalance(), wallet.getCurrency()))));
        modelAndView.addObject("inPockets", pocketService.totalInEuro(pocketService.getAll(user.getId())));
        modelAndView.addObject("recipients", recentPeople.paidBy(user));
        modelAndView.addObject("toPay", requestService.getOpen(user.getId()).stream()
                .filter(RequestEntry::toPay).toList());
        modelAndView.addObject("budgets", budgetService.getProgress(user.getId()).stream()
                .limit(BUDGETS_SHOWN).toList());
        modelAndView.addObject("summary",
                analyticsService.summarise(user.getId(), user.getUsername(), SUMMARY_DAYS));
        modelAndView.addObject("latest",
                transactionService.getLatestByUserId(user.getId(), LATEST_TRANSACTIONS).stream()
                        .map(transaction -> DtoMapper.toMovement(transaction, user.getUsername()))
                        .toList());

        return modelAndView;
    }

    /////////////////////////// We don't need this anymore because Spring Security is doing it /////////////////////////
//    @GetMapping("/logout")
//    public String logout(HttpSession session) {
//
//        session.invalidate();
//
//        return "redirect:/";
//    }
}
