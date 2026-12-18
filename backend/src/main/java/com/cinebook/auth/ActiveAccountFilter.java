package com.cinebook.auth;

import com.cinebook.repository.AccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public final class ActiveAccountFilter extends OncePerRequestFilter {
    private static final RequestMatcher LOGOUT = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/auth/logout");
    private final AccountRepository accounts;
    private final LogoutHandler logout;
    private final AuthErrors errors;

    public ActiveAccountFilter(AccountRepository accounts, LogoutHandler logout, AuthErrors errors) {
        this.accounts = accounts;
        this.logout = logout;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Ending an existing session needs no database access, even during an outage.
        return LOGOUT.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CineBookPrincipal actor) {
            try {
                if (!accounts.isActive(actor.userId())) {
                    logout.logout(request, response, authentication);
                    errors.write(response, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Session expired.");
                    return;
                }
            } catch (DataAccessException ex) {
                errors.write(response, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "Account lookup unavailable.");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
