package com.cinebook.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

@Service
public class LoginSession {
    private final AuthenticationManager manager;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository contexts;

    public LoginSession(AuthenticationManager manager, SessionAuthenticationStrategy sessionStrategy,
                        SecurityContextRepository contexts) {
        this.manager = manager;
        this.sessionStrategy = sessionStrategy;
        this.contexts = contexts;
    }

    public AuthDtos.Identity signIn(AuthDtos.LoginRequest input, HttpServletRequest request,
                                    HttpServletResponse response) {
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(input.username(), input.password());
        var authenticated = manager.authenticate(credentials);
        sessionStrategy.onAuthentication(authenticated, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticated);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return ((CineBookPrincipal) authenticated.getPrincipal()).identity();
    }
}
