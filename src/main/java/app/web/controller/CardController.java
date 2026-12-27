package app.web.controller;

import app.card.model.Card;
import app.card.model.CardColour;
import app.card.model.CardStatus;
import app.card.model.RecurringPayment;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.CardService;
import app.card.service.RecurringPaymentService;
import app.pocket.model.Pocket;
import app.pocket.service.PocketService;
import app.schedule.model.Frequency;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.CardLimitRequest;
import app.web.dto.CardPaymentRequest;
import app.web.dto.CardRequest;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/cards")
public class CardController {

    private static final String PAGE = "/cards";

    private final UserService userService;
    private final CardService cardService;
    private final RecurringPaymentService recurringService;
    private final BlockedShopService blockedShopService;
    private final PocketService pocketService;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public CardController(UserService userService, CardService cardService,
                          RecurringPaymentService recurringService, BlockedShopService blockedShopService,
                          PocketService pocketService, DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.cardService = cardService;
        this.recurringService = recurringService;
        this.blockedShopService = blockedShopService;
        this.pocketService = pocketService;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getCardsPage(@AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);
        List<Card> cards = cardService.getAll(user.getId());
        Map<UUID, BigDecimal> spentThisMonth = new HashMap<>(cardService.getSpentThisMonth(user.getId()));
        cards.forEach(card -> spentThisMonth.putIfAbsent(card.getId(), BigDecimal.ZERO));
        List<RecurringPayment> recurring = recurringService.getAll(user.getId());
        Set<Shop> blocked = blockedShopService.getAll(user.getId());
        Set<Shop> charging = recurring.stream().map(RecurringPayment::getShop).collect(Collectors.toSet());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("cards");
        modelAndView.addObject("cards", cards);
        modelAndView.addObject("count", cards.stream().filter(card -> card.getStatus() != CardStatus.USED).count());
        modelAndView.addObject("spentThisMonth", spentThisMonth);
        modelAndView.addObject("nextMonth", LocalDate.now().withDayOfMonth(1).plusMonths(1));
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("collecting", pocketService.getAll(user.getId()).stream()
                .filter(Pocket::isCollecting)
                .collect(Collectors.toMap(pocket -> pocket.getWallet().getId(), Function.identity())));
        modelAndView.addObject("plan", user.getPlan());
        modelAndView.addObject("canCreate", cardService.canCreate(user));
        modelAndView.addObject("shops", Shop.values());
        modelAndView.addObject("frequencies", Frequency.values());
        modelAndView.addObject("recurring", recurring);
        modelAndView.addObject("blocked", blocked);
        modelAndView.addObject("otherBlocked", blocked.stream().filter(shop -> !charging.contains(shop)).toList());
        modelAndView.addObject("chargedBy", recurring.stream().collect(Collectors.groupingBy(
                payment -> payment.getCard().getId(),
                Collectors.mapping(payment -> payment.getShop().getDisplayName(),
                        Collectors.collectingAndThen(Collectors.toCollection(TreeSet::new),
                                names -> String.join(", ", names))))));
        modelAndView.addObject("colours", CardColour.values());
        // Another one each time, so cards can be told apart without choosing
        modelAndView.addObject("nextColour", CardColour.values()[cards.size() % CardColour.values().length].name());

        return modelAndView;
    }

    @PostMapping
    public String create(@Valid CardRequest cardRequest, BindingResult bindingResult,
                         @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("new-card", bindingResult, redirectAttributes, PAGE, () ->
                "%s is ready to use.".formatted(
                        cardService.create(signedIn(userData), cardRequest).getName()));
    }

    @PostMapping("/{id}/payments")
    public String pay(@PathVariable UUID id, @Valid CardPaymentRequest cardPaymentRequest,
                      BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                      RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("pay-" + id, bindingResult, redirectAttributes, PAGE, () ->
                "/transactions/" + recurringService.pay(signedIn(userData), id, cardPaymentRequest.getShop(),
                        cardPaymentRequest.getAmount(), cardPaymentRequest.getFrequency()).getId());
    }

    @PatchMapping("/{id}/frozen")
    public String setFrozen(@PathVariable UUID id, @RequestParam boolean frozen,
                            @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                (frozen ? "%s is frozen. It declines every payment." : "%s can be used again.").formatted(
                        cardService.setFrozen(signedIn(userData), id, frozen).getName()));
    }

    @PutMapping("/{id}/limit")
    public String setLimit(@PathVariable UUID id, @Valid CardLimitRequest cardLimitRequest,
                           BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                           RedirectAttributes redirectAttributes) {
        return dialogForms.submit("limit-" + id, bindingResult, redirectAttributes, PAGE, () -> {
            Card card = cardService.setLimit(signedIn(userData), id, cardLimitRequest.getLimit());

            return "%s can pay up to %s a month.".formatted(card.getName(),
                    format.money(card.getMonthlyLimit(), card.getWallet().getCurrency()));
        });
    }

    @DeleteMapping("/{id}/limit")
    public String removeLimit(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                              RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                "%s has no monthly limit any more.".formatted(
                        cardService.setLimit(signedIn(userData), id, null).getName()));
    }

    @DeleteMapping("/{id}")
    public String delete(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () ->
                "%s is deleted.".formatted(cardService.delete(signedIn(userData), id).getName()));
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
