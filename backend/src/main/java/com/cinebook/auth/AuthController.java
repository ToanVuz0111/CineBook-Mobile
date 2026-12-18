package com.cinebook.auth;

import org.springframework.security.web.csrf.CsrfToken;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final RegistrationService registration;
    private final LoginSession sessions;
    private final LogoutHandler logout;

    public AuthController(RegistrationService registration, LoginSession sessions, LogoutHandler logout) {
        this.registration = registration;
        this.sessions = sessions;
        this.logout = logout;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.RegisterResponse register(@Valid @RequestBody AuthDtos.RegisterRequest input) {
        return registration.register(input);
    }

    @PostMapping("/login")
    public AuthDtos.Identity login(@Valid @RequestBody AuthDtos.LoginRequest input,
                                   HttpServletRequest request, HttpServletResponse response) {
        return sessions.signIn(input, request, response);
    }

    @GetMapping("/me")
    public AuthDtos.Identity me(@AuthenticationPrincipal CineBookPrincipal actor) {
        return actor.identity();
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication actor) {
        logout.logout(request, response, actor);
    }

    @GetMapping("/csrf")
    public AuthDtos.CsrfResponse csrf(CsrfToken csrfToken) {
        return new AuthDtos.CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken());
    }
}
