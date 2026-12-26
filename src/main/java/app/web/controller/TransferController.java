package app.web.controller;

import app.exception.RejectedException;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.service.WalletService;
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

import java.util.UUID;

@Controller
@RequestMapping("/transfers")
public class TransferController {

    private final UserService userService;
    private final WalletService walletService;
    private final TransactionService transactionService;
    private final PaymentRequestService requestService;
    private final RecentPeople recentPeople;

    @Autowired
    public TransferController(UserService userService, WalletService walletService,
                              TransactionService transactionService, PaymentRequestService requestService,
                              RecentPeople recentPeople) {
        this.userService = userService;
        this.walletService = walletService;
        this.transactionService = transactionService;
        this.requestService = requestService;
        this.recentPeople = recentPeople;
    }

    /**
     * @param wallet the wallet to send from
     * @param again  a transfer to repeat, or one to answer if the money came in
     * @param to     the username of somebody to send to
     */
    @GetMapping
    public ModelAndView getTransferPage(@AuthenticationPrincipal UserData userData,
                                        @RequestParam(required = false) UUID wallet,
                                        @RequestParam(required = false) UUID again,
                                        @RequestParam(required = false) String to) {

        TransferRequest transferRequest = again == null
                ? TransferRequest.builder().walletId(wallet).recipientUsername(to).build()
                : repeat(transactionService.getOwnById(again, userData.getUserId()), userData.getUsername());

        return getForm(userService.getById(userData.getUserId()))
                .addObject("transferRequest", transferRequest);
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

    private ModelAndView getForm(User user) {
        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transfer");
        modelAndView.addObject("user", user);
        modelAndView.addObject("recipients", recentPeople.paidBy(user));
        modelAndView.addObject("latest", recentPeople.transfersOf(user));
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));

        return modelAndView;
    }

    @PostMapping
    public ModelAndView transfer(@Valid TransferRequest transferRequest, BindingResult bindingResult,
                                 @AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());

        if (bindingResult.hasErrors()) {
            return getForm(user);
        }

        try {
            Transaction transaction = walletService.transfer(user, transferRequest);

            return new ModelAndView("redirect:/transactions/" + transaction.getId());
        } catch (RejectedException e) {
            bindingResult.rejectValue(e.getField(), "rejected", e.getMessage());

            return getForm(user);
        }
    }
}
