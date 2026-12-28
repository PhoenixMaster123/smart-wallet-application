package app.web.controller;

import app.exchange.service.ExchangeRates;
import app.group.model.BillGroup;
import app.group.model.GroupMember;
import app.group.model.GroupState;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.group.service.GroupService;
import app.group.service.SettlementService;
import app.language.Texts;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.GroupRequest;
import app.web.dto.InvitationRequest;
import app.web.view.RecentPeople;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** Groups that share their bills, and the people in them. */
@Controller
@RequestMapping("/groups")
public class GroupController {

    private static final String PAGE = "/groups";

    private final UserService userService;
    private final GroupService groupService;
    private final GroupLedger ledger;
    private final GroupBillService billService;
    private final SettlementService settlementService;
    private final PaymentRequestService requestService;
    private final ExchangeRates exchangeRates;
    private final RecentPeople recentPeople;
    private final DialogForms dialogForms;

    @Autowired
    public GroupController(UserService userService, GroupService groupService, GroupLedger ledger,
                           GroupBillService billService, SettlementService settlementService,
                           PaymentRequestService requestService, ExchangeRates exchangeRates,
                           RecentPeople recentPeople, DialogForms dialogForms) {
        this.userService = userService;
        this.groupService = groupService;
        this.ledger = ledger;
        this.billService = billService;
        this.settlementService = settlementService;
        this.requestService = requestService;
        this.exchangeRates = exchangeRates;
        this.recentPeople = recentPeople;
        this.dialogForms = dialogForms;
    }

    @GetMapping
    public ModelAndView getGroupsPage(@AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("groups");
        modelAndView.addObject("groups", groupService.getAll(user.getId()));
        modelAndView.addObject("invitations", groupService.getInvitations(user.getId()));
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));
        modelAndView.addObject("currencies", exchangeRates.getCurrencies());
        modelAndView.addObject("ownCurrency", user.getMainWallet().getCurrency());
        modelAndView.addObject("suggestions", recentPeople.around(user));

        return modelAndView;
    }

    @PostMapping
    public String create(@Valid GroupRequest groupRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("new-group", bindingResult, redirectAttributes, PAGE, () -> {
            BillGroup group = groupService.create(signedIn(userData), groupRequest);
            redirectAttributes.addFlashAttribute(DialogForms.NOTICE, describe(group, groupRequest.getNames().size()));

            return pageOf(group.getId());
        });
    }

    private static String describe(BillGroup group, int invited) {
        return Texts.of(switch (invited) {
            case 0 -> "%s is ready. Invite those who share bills with you.";
            case 1 -> "%s is ready. %d person is invited.";
            default -> "%s is ready. %d people are invited.";
        }, group.getName(), invited);
    }

    @GetMapping("/{id}")
    public ModelAndView getGroupPage(@PathVariable UUID id, @RequestParam(defaultValue = "1") String page,
                                     @AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);
        GroupState state = ledger.getOwn(user.getId(), id);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("group");
        modelAndView.addObject("state", state);
        modelAndView.addObject("own", state.of(user.getId()));
        modelAndView.addObject("debts", settlementService.getOpen(user, state));
        modelAndView.addObject("found", billService.getPage(id,
                page.matches("[1-9]\\d{0,6}") ? Integer.parseInt(page) : 1));
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));
        modelAndView.addObject("ratesDate", exchangeRates.getDate());
        modelAndView.addObject("suggestions", recentPeople.around(user));

        return modelAndView;
    }

    @PatchMapping("/{id}")
    public String rename(@PathVariable UUID id, @Valid GroupRequest groupRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("rename", bindingResult, redirectAttributes, pageOf(id), () ->
                Texts.of("The group is called %s now.",
                        groupService.rename(signedIn(userData), id, groupRequest.getName()).getName()));
    }

    /* ------------------------------------------------------------- the people */

    @PostMapping("/{id}/members")
    public String invite(@PathVariable UUID id, @Valid InvitationRequest invitationRequest,
                         BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.submit("invite", bindingResult, redirectAttributes, pageOf(id), () -> {
            GroupMember member = groupService.invite(signedIn(userData), id, invitationRequest.getUsername());

            return Texts.of("%s is invited to %s.", member.getPerson().getUsername(), member.getGroup().getName());
        });
    }

    @DeleteMapping("/{id}/members/{memberId}")
    public String withdraw(@PathVariable UUID id, @PathVariable UUID memberId,
                           @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, pageOf(id), () -> Texts.of("The invitation to %s is withdrawn.",
                groupService.withdraw(signedIn(userData), id, memberId).getPerson().getUsername()));
    }

    @PutMapping("/{id}/membership")
    public String join(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                       RedirectAttributes redirectAttributes) {
        return dialogForms.pressAndLeave(redirectAttributes, PAGE, () -> {
            BillGroup group = groupService.join(signedIn(userData), id);
            redirectAttributes.addFlashAttribute(DialogForms.NOTICE,
                    Texts.of("You are in %s now.", group.getName()));

            return pageOf(id);
        });
    }

    @DeleteMapping("/{id}/invitation")
    public String decline(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                          RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You declined the invitation to %s.",
                groupService.decline(signedIn(userData), id).getName()));
    }

    @DeleteMapping("/{id}/membership")
    public String leave(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                        RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You have left %s.",
                groupService.leave(signedIn(userData), id).getName()));
    }

    private static String pageOf(UUID id) {
        return PAGE + "/" + id;
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
