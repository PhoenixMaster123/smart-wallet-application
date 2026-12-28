package app.web.controller;

import app.exception.RejectedException;
import app.request.model.PaymentChoice;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.service.WalletService;
import app.web.PaymentLinks;
import app.web.dto.PaymentLink;
import app.web.dto.TransferRequest;
import app.web.mapper.DtoMapper;
import app.web.view.RecentPeople;
import app.web.view.Movement;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/transfers")
public class TransferController {

    private final UserService userService;
    private final WalletService walletService;
    private final TransactionService transactionService;
    private final PaymentRequestService requestService;
    private final RecentPeople recentPeople;
    private final PaymentLinks paymentLinks;

    @Autowired
    public TransferController(UserService userService, WalletService walletService,
                              TransactionService transactionService, PaymentRequestService requestService,
                              RecentPeople recentPeople, PaymentLinks paymentLinks) {
        this.userService = userService;
        this.walletService = walletService;
        this.transactionService = transactionService;
        this.requestService = requestService;
        this.recentPeople = recentPeople;
        this.paymentLinks = paymentLinks;
    }

    /**
     * @param paymentLink somebody to send to, and perhaps what they ask for
     * @param wallet      the wallet to send from
     * @param again       a transfer to repeat, or one to answer if the money came in
     */
    @GetMapping
    public ModelAndView getTransferPage(@Valid PaymentLink paymentLink, BindingResult problems,
                                        @RequestParam(required = false) UUID wallet,
                                        @RequestParam(required = false) UUID again,
                                        @AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());
        PaymentLink link = paymentLinks.clean(paymentLink, problems);
        List<PaymentChoice> choices = getChoices(user, link);

        return getForm(user, link, choices).addObject("transferRequest", again == null
                ? follow(link, choices, wallet)
                : repeat(transactionService.getOwnById(again, userData.getUserId()), userData.getUsername()));
    }

    /** What the link asks for, from each of the wallets. */
    private List<PaymentChoice> getChoices(User user, PaymentLink link) {
        return link.getAsked() == null ? List.of()
                : requestService.getChoices(link.getAsked(), link.getCurrency(), user.getWallets());
    }

    private static TransferRequest follow(PaymentLink link, List<PaymentChoice> choices, UUID wallet) {

        TransferRequest request = TransferRequest.builder()
                .recipientUsername(link.getTo()).walletId(wallet).note(link.getNote()).build();

        // Without enough money in any of them it is the first one that can be used
        choices.stream()
                .min(Comparator.comparing(PaymentChoice::suggested).thenComparing(PaymentChoice::active).reversed())
                .ifPresent(choice -> {
                    request.setWalletId(choice.wallet().getId());
                    request.setAmount(choice.price());
                });

        return request;
    }

    private static TransferRequest repeat(Transaction transaction, String username) {
        Movement movement = DtoMapper.toMovement(transaction, username);
        TransferRequest.TransferRequestBuilder request = TransferRequest.builder();

        if (movement.isPerson()) {
            request.recipientUsername(movement.getTitle());
        }
        if (movement.isPerson() && !movement.isIncoming()) {
            request.walletId(UUID.fromString(movement.getWalletId()))
                    .amount(movement.getAmount())
                    .note(movement.getNote());
        }
        return request.build();
    }

    private ModelAndView getForm(User user, PaymentLink link, List<PaymentChoice> choices) {
        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transfer");
        modelAndView.addObject("user", user);
        modelAndView.addObject("recipients", recentPeople.paidBy(user));
        modelAndView.addObject("latest", recentPeople.transfersOf(user));
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));
        modelAndView.addObject("link", link);
        modelAndView.addObject("prices", choices.stream()
                .collect(Collectors.toMap(choice -> choice.wallet().getId(), PaymentChoice::price)));
        modelAndView.addObject("converted", choices.stream()
                .anyMatch(choice -> !choice.wallet().getCurrency().equals(link.getCurrency())));

        return modelAndView;
    }

    /** @param paymentLink what the form was filled in with at first, to show it again after a mistake */
    @PostMapping
    public ModelAndView transfer(@Valid TransferRequest transferRequest, BindingResult bindingResult,
                                 @Valid PaymentLink paymentLink, BindingResult linkProblems,
                                 @AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());
        PaymentLink link = paymentLinks.clean(paymentLink, linkProblems);

        if (bindingResult.hasErrors()) {
            return getForm(user, link, getChoices(user, link));
        }

        try {
            Transaction transaction = walletService.transfer(user, transferRequest);

            return new ModelAndView("redirect:/transactions/" + transaction.getId());
        } catch (RejectedException e) {
            bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());

            return getForm(user, link, getChoices(user, link));
        }
    }
}
