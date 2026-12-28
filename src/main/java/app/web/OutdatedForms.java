package app.web;

import app.language.Language;
import app.language.Texts;
import app.security.LoginProblem;
import app.security.UserData;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.FlashMapManager;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.support.SessionFlashMapManager;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Objects;

/**
 * A form works only in the session that its page was made for. When that is over,
 * or after a login in another tab, the form is outdated. That is a reason to open
 * its page again, but none to show somebody an error.
 */
@Component
public class OutdatedForms implements AccessDeniedHandler {

    private static final String MESSAGE = "That page was open for too long, so nothing was sent. Try again.";

    private static final URI HOME = URI.create("/home");

    private static final RequestMatcher REGISTRATION = new AntPathRequestMatcher("/register");

    private final AccessDeniedHandler otherRefusals = new AccessDeniedHandlerImpl();

    private final FlashMapManager flashMapManager = new SessionFlashMapManager();

    private final LocaleResolver localeResolver;

    @Autowired
    public OutdatedForms(LocaleResolver localeResolver) {
        this.localeResolver = localeResolver;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException refusal)
            throws IOException, ServletException {

        if (!(refusal instanceof CsrfException)) {
            otherRefusals.handle(request, response, refusal);
        } else if (isSignedIn()) {
            openAgain(findPage(request), request, response);
        } else {
            response.sendRedirect((REGISTRATION.matches(request)
                    ? LoginProblem.OUTDATED_REGISTRATION : LoginProblem.OUTDATED).getPage());
        }
    }

    private static boolean isSignedIn() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        return authentication != null && authentication.getPrincipal() instanceof UserData;
    }

    /** The one with the form, or the first one if the browser does not tell. Never one of another website. */
    private static URI findPage(HttpServletRequest request) {
        try {
            URI page = new URI(Objects.toString(request.getHeader(HttpHeaders.REFERER), ""));
            String path = Objects.toString(page.getRawPath(), "");

            // An address that begins with two slashes leads to another server
            if (Objects.equals(page.getRawAuthority(), request.getHeader(HttpHeaders.HOST))
                    && path.startsWith("/") && !path.startsWith("//")) {
                return page;
            }
        } catch (URISyntaxException e) {
            // No browser sends that
        }
        return HOME;
    }

    private void openAgain(URI page, HttpServletRequest request, HttpServletResponse response) throws IOException {

        // This is before any controller, so nobody has set the language of the request yet
        Language reader = Language.preferred(List.of(localeResolver.resolveLocale(request)));

        FlashMap message = new FlashMap();
        message.put(DialogForms.PROBLEM, Texts.in(reader, MESSAGE));
        message.setTargetRequestPath(page.getRawPath());
        flashMapManager.saveOutputFlashMap(message, request, response);

        response.sendRedirect(page.getRawPath() + (page.getRawQuery() == null ? "" : "?" + page.getRawQuery()));
    }
}
