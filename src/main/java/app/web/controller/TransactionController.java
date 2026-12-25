package app.web.controller;

import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.web.mapper.DtoMapper;
import app.web.view.Movement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    @Autowired
    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping
    public ModelAndView getTransactionHistory(@AuthenticationPrincipal UserData userData) {
        List<Movement> movements = transactionService.getAllByUserId(userData.getUserId()).stream()
                .sorted(Comparator.comparing(Transaction::getCreatedOn).reversed())
                .map(transaction -> DtoMapper.toMovement(transaction, userData.getUsername()))
                .toList();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transactions");
        modelAndView.addObject("movements", movements);

        return modelAndView;
    }

    @GetMapping("/{id}")
    public ModelAndView getTransaction(@PathVariable UUID id, @AuthenticationPrincipal UserData userData) {
        Transaction transaction = transactionService.getOwnById(id, userData.getUserId());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transaction-result");
        modelAndView.addObject("transaction", transaction);
        modelAndView.addObject("movement", DtoMapper.toMovement(transaction, userData.getUsername()));

        return modelAndView;
    }
}
