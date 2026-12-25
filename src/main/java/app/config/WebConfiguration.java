package app.config;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableMethodSecurity
public class WebConfiguration implements WebMvcConfigurer {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception {

        httpSecurity.authorizeHttpRequests(matcher -> matcher
                .requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()
                // An error raised for somebody who is not signed in has to reach its page too
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // The common locations know neither fonts nor an icon with its version in the name
                .requestMatchers("/", "/register", "/fonts/**", "/favicon-*.svg").permitAll()
//              .requestMatchers("admin-panel").hasRole("ADMIN")
//              This is for the admin panel, but we will do it on methods
                .anyRequest().authenticated()
        )
        .formLogin(formLogin -> formLogin
                        .loginPage("/login")
                        //.usernameParameter("email") // if we login with email | our id = email in the login form
                        .defaultSuccessUrl("/home", true)
                        .failureUrl("/login?error")
                        .permitAll()

        )
        .logout(logout -> logout
                .logoutRequestMatcher(new AntPathRequestMatcher("/logout", "GET"))
                .logoutSuccessUrl("/")
        );

        return httpSecurity.build();
    }

    // NOTE: to login with Google or to have 2FA -> we need to use OAuth2 Login
}
