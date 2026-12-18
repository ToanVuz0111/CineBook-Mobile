package com.cinebook.config;

import com.cinebook.auth.AuthErrors;
import com.cinebook.auth.ActiveAccountFilter;
import com.cinebook.repository.AccountRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import java.util.List;

import static org.springframework.http.HttpMethod.*;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(UserDetailsService accounts, PasswordEncoder encoder) {
        var provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean
    SecurityContextRepository securityContexts() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    HttpSessionCsrfTokenRepository csrfTokens() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    SessionAuthenticationStrategy loginStrategy(HttpSessionCsrfTokenRepository tokens) {
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(tokens)));
    }

    @Bean
    LogoutHandler sessionLogout(SecurityContextRepository contexts) {
        var clearSession = new SecurityContextLogoutHandler();
        clearSession.setSecurityContextRepository(contexts);
        return new CompositeLogoutHandler(clearSession, new CookieClearingLogoutHandler("JSESSIONID"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthErrors errors,
            AccountRepository accounts, LogoutHandler sessionLogout,
            HttpSessionCsrfTokenRepository tokens, SecurityContextRepository contexts, Environment environment) throws Exception {
        String id = "/{id:[0-9]+}";
        String movies = "/api/movies";
        String rooms = "/api/rooms";
        String showtimes = "/api/showtimes";
        String bookings = "/api/bookings";
        var pages = PathPatternRequestMatcher.withDefaults();
        var adminPage = pages.matcher(GET, "/admin/index.html");
        var staffPage = pages.matcher(GET, "/staff/index.html");
        var customerPage = pages.matcher(GET, "/customer/index.html");
        var privatePages = new OrRequestMatcher(adminPage, staffPage, customerPage);
        http.formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .securityContext(c -> c.securityContextRepository(contexts).requireExplicitSave(true))
            .csrf(c -> c.csrfTokenRepository(tokens))
            .addFilterBefore(new ActiveAccountFilter(accounts, sessionLogout, errors), AuthorizationFilter.class)
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> {
                    if (privatePages.matches(req)) {
                        res.sendRedirect(req.getContextPath() + "/login.html");
                    } else {
                        errors.write(res, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Authentication required.");
                    }
                })
                .accessDeniedHandler((req, res, ex) ->
                    errors.write(res, HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access denied.")))
            .authorizeHttpRequests(a -> {
                if (environment.matchesProfiles("dev")) {
                    a.requestMatchers(GET, "/api/health/database").permitAll();
                }
                a
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(adminPage).hasRole("ADMIN")
                .requestMatchers(staffPage).hasRole("STAFF")
                .requestMatchers(customerPage).hasRole("CUSTOMER")
                .requestMatchers(GET, "/", "/index.html", "/login.html", "/register.html",
                        "/favicon.ico", "/css/**", "/js/**", "/assets/**").permitAll()
                .requestMatchers(GET, "/api/health", "/api/auth/csrf",
                        movies, movies + id, "/api/genres", showtimes, showtimes + id,
                        showtimes + id + "/seats").permitAll()
                .requestMatchers(POST, "/api/auth/register", "/api/auth/login").permitAll()
                .requestMatchers(POST, "/api/auth/logout").authenticated()
                .requestMatchers(GET, "/api/auth/me").authenticated()
                .requestMatchers(POST, movies, rooms, rooms + id + "/seats").hasRole("ADMIN")
                .requestMatchers(PUT, movies + id).hasRole("ADMIN")
                .requestMatchers(PATCH, movies + id + "/status").hasRole("ADMIN")
                .requestMatchers(GET, "/api/reports/revenue/daily", "/api/reports/revenue/movies").hasRole("ADMIN")
                .requestMatchers(GET, rooms, rooms + id + "/seats", "/api/admin/bookings").hasAnyRole("ADMIN", "STAFF")
                .requestMatchers(POST, showtimes, showtimes + id + "/cancel").hasAnyRole("ADMIN", "STAFF")
                .requestMatchers(PUT, showtimes + id).hasAnyRole("ADMIN", "STAFF")
                .requestMatchers(POST, bookings, bookings + id + "/cancel").hasRole("CUSTOMER")
                .requestMatchers(GET, bookings + "/me").hasRole("CUSTOMER")
                .requestMatchers(GET, "/api/staff/customers").hasRole("STAFF")
                .requestMatchers(POST, "/api/staff/bookings").hasRole("STAFF")
                .requestMatchers(GET, bookings + id).hasAnyRole("CUSTOMER", "ADMIN", "STAFF")
                .anyRequest().denyAll();
            });
        return http.build();
    }
}
