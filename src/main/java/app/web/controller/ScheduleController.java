package app.web.controller;

import app.language.Texts;
import app.request.service.PaymentRequestService;
import app.schedule.model.Frequency;
import app.schedule.model.ScheduledTransfer;
import app.schedule.service.ScheduledTransferService;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.ScheduleRequest;
import app.web.view.RecentPeople;
import app.web.view.ViewFormat;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.UUID;

@Controller
@RequestMapping("/scheduled")
public class ScheduleController {

    private static final String PAGE = "/scheduled";

    private final UserService userService;
    private final ScheduledTransferService scheduleService;
    private final PaymentRequestService requestService;
    private final RecentPeople recentPeople;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public ScheduleController(UserService userService, ScheduledTransferService scheduleService,
                              PaymentRequestService requestService, RecentPeople recentPeople,
                              DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.scheduleService = scheduleService;
        this.requestService = requestService;
        this.recentPeople = recentPeople;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getScheduledPage(@AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("scheduled");
        modelAndView.addObject("comingUp", scheduleService.getComingUp(user.getId()));
        modelAndView.addObject("done", scheduleService.getDone(user.getId()));
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("suggestions", recentPeople.paidBy(user));
        modelAndView.addObject("frequencies", Frequency.values());
        modelAndView.addObject("tomorrow", LocalDate.now().plusDays(1));

        return modelAndView;
    }

    @PostMapping
    public String schedule(@Valid ScheduleRequest scheduleRequest, BindingResult bindingResult,
                           @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("new-schedule", bindingResult, redirectAttributes, PAGE, () ->
                describe(scheduleService.create(signedIn(userData), scheduleRequest)));
    }

    private String describe(ScheduledTransfer transfer) {

        String amount = format.money(transfer.getAmount(), transfer.getWallet().getCurrency());
        String recipient = transfer.getRecipient().getUsername();
        String firstDay = format.date(transfer.getFirstDay());

        return transfer.isRepeating()
                ? Texts.of("%s goes to %s %s, first on %s.", amount, recipient,
                        Texts.inSentence(transfer.getFrequency().getLabel()), firstDay)
                : Texts.of("%s goes to %s on %s.", amount, recipient, firstDay);
    }

    @PatchMapping("/{id}/paused")
    public String setPaused(@PathVariable UUID id, @RequestParam boolean paused,
                            @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> {
            ScheduledTransfer transfer = scheduleService.setPaused(signedIn(userData), id, paused);
            String recipient = transfer.getRecipient().getUsername();

            return paused ? Texts.of("The transfers to %s are paused.", recipient)
                    : Texts.of("The next transfer to %s is on %s.", recipient, format.date(transfer.getNextDate()));
        });
    }

    @DeleteMapping("/{id}")
    public String remove(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("The transfer to %s is no longer scheduled.",
                scheduleService.remove(signedIn(userData), id).getRecipient().getUsername()));
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
