package app.web.controller;

import app.exception.RejectedException;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.service.WalletService;
import app.web.dto.TransferRequest;
import app.web.mapper.DtoMapper;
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

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/transfers")
public class TransferController {

    private static final int RECIPIENTS_SUGGESTED = 5;

    /** How many of the latest movements are searched for them. */
    private static final int MOVEMENTS_SEARCHED = 100;

    private final UserService userService;
    private final WalletService walletService;
    private final TransactionService transactionService;

    @Autowired
    public TransferController(UserService userService, WalletService walletService,
                              TransactionService transactionService) {
        this.userService = userService;
        this.walletService = walletService;
        this.transactionService = transactionService;
    }

    /**
     * @param wallet the wallet to send from
     * @param again  a transfer to repeat, or one to answer if the money came in
     */
    @GetMapping
    public ModelAndView getTransferPage(@AuthenticationPrincipal UserData userData,
                                        @RequestParam(required = false) UUID wallet,
                                        @RequestParam(required = false) UUID again) {

        TransferRequest transferRequest = again == null
                ? TransferRequest.builder().walletId(wallet).build()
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
        List<String> recipients = transactionService.getLatestByUserId(user.getId(), MOVEMENTS_SEARCHED).stream()
                .map(transaction -> DtoMapper.toMovement(transaction, user.getUsername()))
                .filter(movement -> movement.isPerson() && !movement.isIncoming() && !movement.isFailed())
                .map(Movement::getTitle)
                .distinct()
                .limit(RECIPIENTS_SUGGESTED)
                .toList();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transfer");
        modelAndView.addObject("user", user);
        modelAndView.addObject("recipients", recipients);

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
