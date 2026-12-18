package com.cinebook.auth;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@RestControllerAdvice(basePackageClasses = AuthController.class)
public class AuthErrors {
    public record ErrorBody(String code, String message) {}

    private final ObjectMapper mapper;

    public AuthErrors(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public void write(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), new ErrorBody(code, message));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ErrorBody> invalidRequest() {
        return ResponseEntity.badRequest().body(new ErrorBody("VALIDATION_ERROR", "Invalid request."));
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<ErrorBody> invalidCredentials() {
        return ResponseEntity.status(401).body(new ErrorBody("INVALID_CREDENTIALS", "Invalid credentials."));
    }

    @ExceptionHandler(DisabledException.class)
    ResponseEntity<ErrorBody> inactive() {
        return ResponseEntity.status(403).body(new ErrorBody("ACCESS_DENIED", "Access denied."));
    }

    public static class UsernameAlreadyExists extends RuntimeException {}

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
            InternalAuthenticationServiceException.class})
    ResponseEntity<ErrorBody> databaseUnavailable() {
        return ResponseEntity.status(503).body(new ErrorBody("SERVICE_UNAVAILABLE", "Account service unavailable."));
    }

    @ExceptionHandler(UsernameAlreadyExists.class)
    ResponseEntity<ErrorBody> duplicateUsername() {
        return ResponseEntity.status(409).body(new ErrorBody("USERNAME_ALREADY_EXISTS", "Username already exists."));
    }
}
