package app.web;

import app.exception.RejectedException;
import app.web.view.RejectedForm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.function.Supplier;

/**
 * Handles the forms and buttons that belong to a page instead of having one of
 * their own. Each of them ends in a redirect back to that page, which then shows
 * what happened. Reloading it never sends anything a second time.
 */
@Component
public class DialogForms {

    /** The form to open again, see {@link RejectedForm}. */
    public static final String REJECTED = "rejected";

    /** What was done, as a sentence. */
    public static final String NOTICE = "notice";

    /** Why nothing was done, where there is no field to say it at. */
    public static final String PROBLEM = "problem";

    private final MessageSource messageSource;

    @Autowired
    public DialogForms(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    /**
     * @param dialog the id of the dialog the form is in
     * @param page   where it is, and where to return to
     * @param action does what the form asks for and says what it did
     */
    public String submit(String dialog, BindingResult form, RedirectAttributes redirect, String page,
                         Supplier<String> action) {
        return submitAndLeave(dialog, form, redirect, page, () -> {
            redirect.addFlashAttribute(NOTICE, action.get());

            return page;
        });
    }

    /**
     * For a form that leads on to another page, which then shows what happened.
     *
     * @param action does what the form asks for and returns the address of that page
     */
    public String submitAndLeave(String dialog, BindingResult form, RedirectAttributes redirect, String page,
                                 Supplier<String> action) {
        if (!form.hasErrors()) {
            try {
                return "redirect:" + action.get();
            } catch (RejectedException e) {
                if (e.getField() == null) {
                    // The dialog may not even be there anymore
                    redirect.addFlashAttribute(PROBLEM, e.getLocalizedMessage());

                    return "redirect:" + page;
                }
                form.rejectValue(e.getField(), "rejected", e.getLocalizedMessage());
            }
        }
        redirect.addFlashAttribute(REJECTED, RejectedForm.of(dialog, form, messageSource));

        return "redirect:" + page;
    }

    /** For a button on its own, which has no field that could be wrong. */
    public String press(RedirectAttributes redirect, String page, Supplier<String> action) {
        return pressAndLeave(redirect, page, () -> {
            redirect.addFlashAttribute(NOTICE, action.get());

            return page;
        });
    }

    /** For a button that leads on to another page. If nothing comes of it, the old one says why. */
    public String pressAndLeave(RedirectAttributes redirect, String page, Supplier<String> action) {
        try {
            return "redirect:" + action.get();
        } catch (RejectedException e) {
            redirect.addFlashAttribute(PROBLEM, e.getLocalizedMessage());

            return "redirect:" + page;
        }
    }
}
