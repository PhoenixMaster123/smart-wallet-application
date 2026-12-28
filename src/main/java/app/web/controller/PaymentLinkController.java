package app.web.controller;

import app.exception.NotFoundException;
import app.language.Texts;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.web.DialogForms;
import app.web.PaymentLinks;
import app.web.dto.PaymentLink;
import app.web.view.QrCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Getting paid with a link: the page that people have theirs from, and where it leads others. */
@Controller
public class PaymentLinkController {

    private static final String OWN_PAGE = "/requests/link";

    private final UserService userService;
    private final PaymentRequestService requestService;
    private final PaymentLinks paymentLinks;
    private final RequestCache requestCache;

    @Autowired
    public PaymentLinkController(UserService userService, PaymentRequestService requestService,
                                 PaymentLinks paymentLinks, RequestCache requestCache) {
        this.userService = userService;
        this.requestService = requestService;
        this.paymentLinks = paymentLinks;
        this.requestCache = requestCache;
    }

    /** The page asks for itself again while its form is filled in. */
    @GetMapping(OWN_PAGE)
    public ModelAndView getOwnLink(@Valid PaymentLink paymentLink, BindingResult problems,
                                   @AuthenticationPrincipal UserData userData) {

        User user = userService.getById(userData.getUserId());
        paymentLink.setTo(user.getUsername());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("payment-link");
        modelAndView.addObject("currencies",
                user.getOwnWallets().stream().map(Wallet::getCurrency).distinct().toList());
        modelAndView.addObject("waiting", requestService.countToPay(user.getId()));

        // Without something that was typed it would not be the link that its owner wants
        if (!problems.hasFieldErrors("asked") && !problems.hasFieldErrors("note")) {
            PaymentLink link = paymentLinks.clean(paymentLink, problems);
            String address = paymentLinks.addressOf(link);
            modelAndView.addObject("link", link);
            modelAndView.addObject("address", address);
            modelAndView.addObject("qrCode", QrCode.of(address));
        }
        return modelAndView;
    }

    /** A link of somebody else. It only ever leads to a transfer that is filled in. */
    @GetMapping(PaymentLinks.PAGE)
    public ModelAndView open(@Valid PaymentLink paymentLink, BindingResult problems,
                             @AuthenticationPrincipal UserData userData, HttpServletRequest request,
                             HttpServletResponse response, RedirectAttributes redirectAttributes) {

        if (problems.hasFieldErrors("to")) {
            throw new NotFoundException("Nobody is called " + paymentLink.getTo());
        }

        PaymentLink link = paymentLinks.clean(paymentLink, problems);

        if (userData == null) {
            // The login leads back here
            requestCache.saveRequest(request, response);

            return new ModelAndView("pay", "link", link);
        }

        if (!link.getTo().equalsIgnoreCase(userData.getUsername())) {
            return new ModelAndView("forward:/transfers");
        }

        redirectAttributes.addAttribute("asked", link.getAsked());
        redirectAttributes.addAttribute("currency", link.getCurrency());
        redirectAttributes.addAttribute("note", link.getNote());
        redirectAttributes.addFlashAttribute(DialogForms.NOTICE,
                Texts.of("This is your own link. Send it to somebody who should pay you."));

        return new ModelAndView("redirect:" + OWN_PAGE);
    }
}
