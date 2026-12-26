package app.security;

import app.device.model.Browser;
import app.device.service.KnownBrowsers;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.util.UUID;

/** Remembers in which browser somebody has logged in, and leads on to where they wanted to go. */
@Component
public class LoginSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    /** Tells the browsers of somebody apart. Nobody gets in with it. */
    private static final String COOKIE = "browser";

    private final Sessions sessions;
    private final KnownBrowsers knownBrowsers;

    @Autowired
    public LoginSuccessHandler(Sessions sessions, KnownBrowsers knownBrowsers, RequestCache requestCache) {
        this.sessions = sessions;
        this.knownBrowsers = knownBrowsers;
        setDefaultTargetUrl("/home");
        setRequestCache(requestCache);
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws ServletException, IOException {

        UserData user = (UserData) authentication.getPrincipal();
        Browser browser = Browser.of(request.getHeader(HttpHeaders.USER_AGENT));
        String token = tokenOf(request);

        sessions.begin(request.getSession().getId(), browser);
        try {
            knownBrowsers.loggedIn(user.getUserId(), token, browser);
        } catch (DataIntegrityViolationException e) {
            // Logged in twice at the same moment, so the other login has stored it
            logger.debug("The browser is known by now", e);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, token)
                .path("/").maxAge(KnownBrowsers.REMEMBERED).httpOnly(true).secure(request.isSecure()).sameSite("Lax")
                .build().toString());

        super.onAuthenticationSuccess(request, response, authentication);
    }

    /** What the browser has kept since the last login. A new one if that is nothing, or not from here. */
    private static String tokenOf(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE);
        try {
            return UUID.fromString(cookie == null ? "" : cookie.getValue()).toString();
        } catch (IllegalArgumentException e) {
            return UUID.randomUUID().toString();
        }
    }
}
