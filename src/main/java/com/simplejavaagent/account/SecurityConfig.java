package com.simplejavaagent.account;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;

import com.simplejavaagent.account.SignInLimit.TooManyTriesException;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/** Sign-in with a name and password, kept in a session cookie. */
@Configuration
class SecurityConfig {

    private static final int MAX_NAME = 100; // As in AccountController.

    @Bean
    SecurityFilterChain security(HttpSecurity http, SessionRegistry sessions) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests
                        // The rest of a streamed reply; the request itself was checked when it arrived.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/session", "/api/setup", "/api/login", "/api/shared/**").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll()) // The web page; it holds no data.
                .formLogin(login -> login
                        .loginPage("/")
                        .loginProcessingUrl("/api/login")
                        .successHandler((request, response, user) -> response.setStatus(HttpStatus.NO_CONTENT.value()))
                        .failureHandler(SecurityConfig::refuse))
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .csrf(csrf -> csrf.spa())
                .headers(headers -> headers
                        // Other sites under the same domain may not have HTTPS.
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(false))
                        .contentSecurityPolicy(policy -> policy.policyDirectives(
                        "default-src 'self'; img-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'")))
                .sessionManagement(session -> session
                        .maximumSessions(-1)
                        .sessionRegistry(sessions)
                        .expiredSessionStrategy(event -> event.getResponse().setStatus(HttpStatus.UNAUTHORIZED.value())))
                .build();
    }

    private static void refuse(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        if (e instanceof TooManyTriesException tooMany) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(tooMany.seconds()));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("{\"detail\": \"" + tooMany.getMessage() + "\"}");
        } else {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
        }
    }

    @Bean
    SignInLimit signInLimit(@Value("${app.sign-in.max-tries}") int maxTries, @Value("${app.sign-in.wait}") Duration wait) {
        return new SignInLimit(maxTries, wait, Clock.systemUTC());
    }

    @Bean
    AuthenticationProvider passwordCheck(AccountRepository accounts, PasswordEncoder passwords, SignInLimit limit) {
        UserDetailsService byName = name -> accounts.findByName(name)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
        DaoAuthenticationProvider check = new DaoAuthenticationProvider(byName) {

            @Override
            public Authentication authenticate(Authentication attempt) {
                if (attempt.getName().length() > MAX_NAME) {
                    throw new BadCredentialsException("No account has such a long name"); // Nor is it worth remembering.
                }
                limit.begin(attempt.getName());
                Authentication result = super.authenticate(attempt);
                limit.clear(attempt.getName());
                return result;
            }
        };
        check.setPasswordEncoder(passwords);
        return check;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /** Removes ended sessions from the registry. */
    @Bean
    HttpSessionEventPublisher sessionEvents() {
        return new HttpSessionEventPublisher();
    }
}
