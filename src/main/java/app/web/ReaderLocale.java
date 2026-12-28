package app.web;

import app.language.Language;
import app.security.UserData;
import app.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;

import java.util.Collections;
import java.util.Locale;
import java.util.Optional;

/**
 * Everybody reads the application in the language that they have chosen in their profile, or else in the one that
 * their browser asks for. It is looked up once per request.
 */
@Component(DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
public class ReaderLocale implements LocaleResolver {

    private static final String FOUND = ReaderLocale.class.getName();

    private final UserRepository userRepository;

    @Autowired
    public ReaderLocale(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {

        if (request.getAttribute(FOUND) == null) {
            request.setAttribute(FOUND, getChosen().orElseGet(() -> getAskedFor(request)).getLocale());
        }
        return (Locale) request.getAttribute(FOUND);
    }

    private Optional<Language> getChosen() {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !(authentication.getPrincipal() instanceof UserData person)) {
            return Optional.empty();
        }
        try {
            return userRepository.findLanguageById(person.getUserId());
        } catch (DataAccessException | TransactionException e) {
            // Whoever is told about that can also read it in the language of their browser
            return Optional.empty();
        }
    }

    /** Without the header, the request would answer with the language of this computer. */
    private static Language getAskedFor(HttpServletRequest request) {
        return request.getHeader(HttpHeaders.ACCEPT_LANGUAGE) == null
                ? Language.ENGLISH : Language.preferred(Collections.list(request.getLocales()));
    }

    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        throw new UnsupportedOperationException("The language is chosen in the profile");
    }
}
