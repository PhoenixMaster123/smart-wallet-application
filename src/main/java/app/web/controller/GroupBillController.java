package app.web.controller;

import app.exception.RejectedException;
import app.exchange.service.ExchangeRates;
import app.group.model.BillKind;
import app.group.model.GroupBill;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.language.Texts;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.web.DialogForms;
import app.web.dto.BillRequest;
import app.web.mapper.DtoMapper;
import app.web.view.Movement;
import app.web.view.ViewFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** What the people of a group have paid for each other. */
@Controller
@RequestMapping("/groups/{id}")
public class GroupBillController {

    private static final String PAGE = "/groups/%s";

    private final UserService userService;
    private final GroupLedger ledger;
    private final GroupBillService billService;
    private final TransactionService transactionService;
    private final PaymentRequestService requestService;
    private final ExchangeRates exchangeRates;
    private final DialogForms dialogForms;
    private final ViewFormat format;

    @Autowired
    public GroupBillController(UserService userService, GroupLedger ledger, GroupBillService billService,
                               TransactionService transactionService, PaymentRequestService requestService,
                               ExchangeRates exchangeRates, DialogForms dialogForms, ViewFormat format) {
        this.userService = userService;
        this.ledger = ledger;
        this.billService = billService;
        this.transactionService = transactionService;
        this.requestService = requestService;
        this.exchangeRates = exchangeRates;
        this.dialogForms = dialogForms;
        this.format = format;
    }

    /**
     * The form for a bill, with the shares for what is in the address. The page asks for them again while it is
     * filled in, so what is not finished yet is no mistake.
     *
     * @param amount missing if nobody has filled in anything yet. Everybody takes part then
     */
    @GetMapping("/bill")
    public ModelAndView getBillPage(@PathVariable UUID id, @Valid @ModelAttribute("typed") BillRequest typed,
                                    BindingResult problems, @RequestParam(required = false) String amount,
                                    @AuthenticationPrincipal UserData userData) {
        GroupState state = ledger.getOwn(userData.getUserId(), id);

        return amount != null ? getForm(state, typed, !problems.hasFieldErrors("amount"), userData)
                : getForm(state, begin(state, typed.getPayment(), userData), typed.getPayment() != null, userData);
    }

    /** @param paymentId a card payment to begin with, or null */
    private BillRequest begin(GroupState state, UUID paymentId, UserData userData) {

        BillRequest.BillRequestBuilder bill = BillRequest.builder()
                .paidBy(state.of(userData.getUserId()).member())
                .people(state.people().stream().map(GroupPerson::member).toList());

        if (paymentId != null) {
            Transaction payment = transactionService.getOwnById(paymentId, userData.getUserId());
            bill.payment(paymentId)
                    .description(DtoMapper.toMovement(payment, userData.getUsername()).getTitle())
                    .amount(exchangeRates.convert(payment.getAmount(), payment.getCurrency(),
                            state.group().getCurrency()));
        }
        return bill.build();
    }

    @PostMapping("/bill")
    public ModelAndView add(@PathVariable UUID id, @Valid BillRequest billRequest, BindingResult bindingResult,
                            @AuthenticationPrincipal UserData userData, RedirectAttributes redirectAttributes) {
        if (!bindingResult.hasErrors()) {
            try {
                GroupBill bill = billService.add(signedIn(userData), id, billRequest);
                redirectAttributes.addFlashAttribute(DialogForms.NOTICE, describe(bill, billRequest, userData));

                return new ModelAndView("redirect:" + PAGE.formatted(id));
            } catch (RejectedException e) {
                bindingResult.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());
            }
        }

        return getForm(ledger.getOwn(userData.getUserId(), id), billRequest,
                !bindingResult.hasFieldErrors("amount"), userData);
    }

    private String describe(GroupBill bill, BillRequest form, UserData userData) {
        GroupState state = ledger.getOwn(userData.getUserId(), bill.getGroup().getId());
        BigDecimal own = share(state, form, userData).get(state.of(userData.getUserId()));

        return own == null ? Texts.of("%s is added.", bill.getDescription())
                : Texts.of("%s is added. Your share is %s.", bill.getDescription(),
                        format.money(own, bill.getGroup().getCurrency()));
    }

    private ModelAndView getForm(GroupState state, BillRequest form, boolean amountIsFine, UserData userData) {

        List<Movement> payments = billService.getPaymentsToShare(userData.getUserId(), state.group().getId())
                .stream().map(payment -> DtoMapper.toMovement(payment, userData.getUsername())).toList();

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("bill");
        modelAndView.addObject("billRequest", form);
        modelAndView.addObject("state", state);
        modelAndView.addObject("own", state.of(userData.getUserId()));
        modelAndView.addObject("shares", amountIsFine && form.getAmount() != null
                ? share(state, form, userData) : Map.of());
        modelAndView.addObject("payments", payments);
        modelAndView.addObject("waiting", requestService.countToPay(userData.getUserId()));

        return modelAndView;
    }

    /** Nobody, as long as it is not clear who has paid or who takes part. */
    private static Map<GroupPerson, BigDecimal> share(GroupState state, BillRequest form, UserData userData) {

        GroupPerson paidBy = GroupBillService.getPayer(state, userData.getUserId(), form).orElse(null);
        List<GroupPerson> people = form.getPeople() == null ? List.of() : form.getPeople().stream().distinct()
                .map(member -> state.find(member).orElse(null)).filter(Objects::nonNull).toList();

        return paidBy == null || people.isEmpty() ? Map.of()
                : GroupBillService.share(form.getAmount(), paidBy, people);
    }

    @DeleteMapping("/bills/{billId}")
    public String remove(@PathVariable UUID id, @PathVariable UUID billId, @AuthenticationPrincipal UserData userData,
                         RedirectAttributes redirectAttributes) {
        return dialogForms.press(redirectAttributes, PAGE.formatted(id), () -> {
            GroupBill bill = billService.remove(signedIn(userData), id, billId);

            return bill.getKind() == BillKind.CASH ? Texts.of("This is no longer marked as paid.")
                    : Texts.of("%s is removed.", bill.getDescription());
        });
    }

    private User signedIn(UserData userData) {
        return userService.getById(userData.getUserId());
    }
}
