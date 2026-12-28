package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.group.service.SettlementService;
import app.language.Texts;
import app.request.model.PaymentChoice;
import app.request.model.PaymentRequest;
import app.request.model.RequestEntry;
import app.request.model.Split;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.DialogForms;
import app.web.dto.AskRequest;
import app.web.dto.PayRequest;
import app.web.dto.SplitRequest;
import app.web.mapper.DtoMapper;
import app.web.view.Movement;
import app.web.view.RecentPeople;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/requests")
public class RequestController {

    private static final String PAGE = "/requests";

    /** Card payments beside the form to split one of them. */
    private static final int BILLS_SHOWN = 5;

    private final UserService userService;
    private final WalletService walletService;
    private final TransactionService transactionService;
    private final PaymentRequestService requestService;
    private final SettlementService settlementService;
    private final ExchangeRates exchangeRates;
    private final RecentPeople recentPeople;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public RequestController(UserService userService, WalletService walletService,
                             TransactionService transactionService, PaymentRequestService requestService,
                             SettlementService settlementService, ExchangeRates exchangeRates,
                             RecentPeople recentPeople, DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.walletService = walletService;
        this.transactionService = transactionService;
        this.requestService = requestService;
        this.settlementService = settlementService;
        this.exchangeRates = exchangeRates;
        this.recentPeople = recentPeople;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    @GetMapping
    public ModelAndView getRequestsPage(@AuthenticationPrincipal UserData userData) {
        User user = signedIn(userData);
        Map<Boolean, List<RequestEntry>> open = requestService.getOpen(user.getId()).stream()
                .collect(Collectors.partitioningBy(RequestEntry::toPay));
        List<RequestEntry> toPay = open.get(true);

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("requests");
        modelAndView.addObject("toPay", toPay);
        modelAndView.addObject("choices", toPay.stream().collect(Collectors.toMap(
                RequestEntry::id, request -> getChoices(request, user))));
        modelAndView.addObject("asked", open.get(false));
        modelAndView.addObject("answered", requestService.getAnswered(user.getId()));
        modelAndView.addObject("waiting", toPay.size());
        modelAndView.addObject("ratesDate", exchangeRates.getDate());
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("suggestions", recentPeople.around(user));

        return modelAndView;
    }

    /** What it would take from each of the wallets. If the two share one, the money may already go into that. */
    private List<PaymentChoice> getChoices(RequestEntry request, User user) {
        return requestService.getChoices(request.amount(), request.currency(), user.getWallets().stream()
                .filter(wallet -> !wallet.getId().equals(request.wallet())).toList());
    }

    @PostMapping
    public String ask(@Valid AskRequest askRequest, BindingResult bindingResult,
                      @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submit("new-request", bindingResult, redirectAttributes, PAGE, () -> {
            PaymentRequest request = requestService.ask(signedIn(userData), askRequest);

            return describe(request);
        });
    }

    @PostMapping("/{id}/payment")
    public String pay(@PathVariable UUID id, @Valid PayRequest payRequest, BindingResult bindingResult,
                      @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        return dialogForms.submitAndLeave("pay-" + id, bindingResult, redirectAttributes, PAGE, () ->
                "/transactions/" + pay(signedIn(userData), id, payRequest).getId());
    }

    /** What somebody owes in a group is settled there with the payment. */
    private Transaction pay(User payer, UUID id, PayRequest payRequest) {
        return settlementService.getGroupOf(id)
                .map(group -> settlementService.payRequest(payer, group, id, payRequest))
                .orElseGet(() -> requestService.pay(payer, id, payRequest));
    }

    @PatchMapping("/{id}/declined")
    public String decline(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                          RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("You declined the request from %s.",
                requestService.decline(signedIn(userData), id).getRequester().getUsername()));
    }

    @PatchMapping("/{id}/cancelled")
    public String cancel(@PathVariable UUID id, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE, () -> Texts.of("Your request to %s is cancelled.",
                requestService.cancel(signedIn(userData), id).getPayer().getUsername()));
    }

    /**
     * The form for a bill, with the shares for what is in the address. The page asks for
     * them again while it is filled in, so what is not finished yet is no mistake.
     *
     * @param bill a payment to start from
     */
    @GetMapping("/split")
    public ModelAndView getSplitPage(@Valid @ModelAttribute("typed") SplitRequest typed, BindingResult problems,
                                     @RequestParam(required = false) UUID bill,
                                     @AuthenticationPrincipal UserData userData) {
        SplitRequest known = bill == null ? typed : toSplit(DtoMapper.toMovement(
                transactionService.getOwnById(bill, userData.getUserId()), userData.getUsername()));

        return getSplitForm(signedIn(userData), known, bill != null || !problems.hasFieldErrors("amount"));
    }

    private static SplitRequest toSplit(Movement payment) {
        return SplitRequest.builder()
                .amount(payment.getAmount())
                .wallet(UUID.fromString(payment.getWalletId()))
                .note(payment.getTitle())
                .build();
    }

    @PostMapping("/split")
    public ModelAndView split(@Valid SplitRequest splitRequest, BindingResult bindingResult,
                              @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        User user = signedIn(userData);

        if (!bindingResult.hasErrors()) {
            try {
                redirectAttributes.addFlashAttribute(DialogForms.NOTICE,
                        describe(requestService.split(user, splitRequest)));

                return new ModelAndView("redirect:" + PAGE);
            } catch (RejectedException e) {
                bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());
            }
        }

        return getSplitForm(user, splitRequest, !bindingResult.hasFieldErrors("amount"));
    }

    private String describe(List<PaymentRequest> requests) {
        PaymentRequest first = requests.get(0);
        BigDecimal sum = requests.stream().map(PaymentRequest::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

        return requests.size() == 1 ? describe(first)
                : Texts.of("You requested %s from %d people.", money(sum, first), requests.size());
    }

    private String describe(PaymentRequest request) {
        return Texts.of("You requested %s from %s.",
                money(request.getAmount(), request), request.getPayer().getUsername());
    }

    private ModelAndView getSplitForm(User user, SplitRequest request, boolean amountIsFine) {
        // The one that was chosen, or the one the form shows first
        Wallet into = user.getWallets().stream()
                .filter(walletService::isActiveWallet)
                .min(Comparator.comparing(wallet -> !wallet.getId().equals(request.getWallet())))
                .orElse(user.getWallets().get(0));
        boolean complete = amountIsFine && request.getAmount() != null && !request.getNames().isEmpty();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("split");
        modelAndView.addObject("splitRequest", request);
        modelAndView.addObject("split", !complete ? null
                : Split.of(request.getAmount(), request.getNames(), request.isSharing()));
        modelAndView.addObject("currency", into.getCurrency());
        modelAndView.addObject("wallets", user.getWallets());
        modelAndView.addObject("suggestions", recentPeople.around(user));
        modelAndView.addObject("bills", transactionService.getLatestByCard(user.getId(), BILLS_SHOWN).stream()
                .map(payment -> DtoMapper.toMovement(payment, user.getUsername())).toList());
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));

        return modelAndView;
    }

    private String money(BigDecimal amount, PaymentRequest request) {
        return format.money(amount, request.getWallet().getCurrency());
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
