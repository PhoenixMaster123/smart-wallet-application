package app.config;

import app.security.CodeLogin;
import app.security.LoginFailureHandler;
import app.security.LoginProblem;
import app.security.LoginSuccessHandler;
import app.security.PasswordLogin;
import app.web.OutdatedForms;
import app.web.PaymentLinks;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatchers;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.stream.Stream;

@Configuration
@EnableMethodSecurity
public class WebConfiguration implements WebMvcConfigurer {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity, PasswordLogin passwordLogin,
                                                   CodeLogin codeLogin, LoginSuccessHandler loginSuccessHandler,
                                                   LoginFailureHandler loginFailureHandler,
                                                   SessionRegistry sessionRegistry,
                                                   OutdatedForms outdatedForms) throws Exception {

        httpSecurity.authorizeHttpRequests(matcher -> matcher
                .requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()
                // An error raised for somebody who is not signed in has to reach its page too
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // The common locations know neither fonts nor files with their version in the name
                .requestMatchers("/", "/login", CodeLogin.PAGE, "/register", PaymentLinks.PAGE,
                        "/fonts/**", "/favicon-*.svg", "/manifest-*.webmanifest").permitAll()
//              .requestMatchers("admin-panel").hasRole("ADMIN")
//              This is for the admin panel, but we will do it on methods
                .anyRequest().authenticated()
        )
        .authenticationManager(passwordLogin)
        .formLogin(formLogin -> formLogin
                        .loginPage("/login")
                        //.usernameParameter("email") // if we login with email | our id = email in the login form
                        .successHandler(loginSuccessHandler)
                        .failureHandler(loginFailureHandler)
                        .permitAll()

        )
        .with(codeLogin, Customizer.withDefaults())
        // As many at once as somebody likes. The registry knows them, so they can be ended from another one
        .sessionManagement(session -> session
                .maximumSessions(-1)
                .sessionRegistry(sessionRegistry)
                .expiredUrl(LoginProblem.ENDED.getPage())
        )
        .exceptionHandling(refusals -> refusals.accessDeniedHandler(outdatedForms))
        .logout(logout -> logout
                .logoutRequestMatcher(new AntPathRequestMatcher("/logout", "GET"))
                .logoutSuccessUrl("/")
        );

        return httpSecurity.build();
    }

    /**
     * After the login people get back to a link they have opened before it, or to one of the shortcuts in
     * static/manifest.webmanifest. All others get to their home page.
     */
    @Bean
    public RequestCache requestCache() {
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setRequestMatcher(RequestMatchers.anyOf(
                Stream.of(PaymentLinks.PAGE, "/transfers", "/requests", "/exchange")
                        .map(page -> new AntPathRequestMatcher(page, "GET")).toArray(RequestMatcher[]::new)));

        return requestCache;
    }

    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /** Tells the registry when a session is over or gets another ID. */
    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    // NOTE: to login with Google -> we need to use OAuth2 Login
}
