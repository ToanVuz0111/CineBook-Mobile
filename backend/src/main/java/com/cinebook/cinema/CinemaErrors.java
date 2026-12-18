package com.cinebook.cinema;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice(basePackageClasses = {MovieController.class, RoomController.class, ShowtimeController.class})
public class CinemaErrors {
    public record ErrorBody(String code, String message, Map<String, String> fieldErrors) {
        public ErrorBody(String code, String message) {
            this(code, message, null);
        }
    }

    public static class CinemaException extends RuntimeException {
        private final HttpStatus status;
        private final String code;

        public CinemaException(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public HttpStatus status() {
            return status;
        }

        public String code() {
            return code;
        }
    }

    public static CinemaException validation(String message) {
        return new CinemaException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    public static CinemaException invalidGenre(String message) {
        return new CinemaException(HttpStatus.BAD_REQUEST, "INVALID_GENRE", message);
    }

    public static CinemaException badRequest(String code, String message) {
        return new CinemaException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static CinemaException forbidden(String message) {
        return new CinemaException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", message);
    }

    public static CinemaException notFound(String code, String message) {
        return new CinemaException(HttpStatus.NOT_FOUND, code, message);
    }

    public static CinemaException conflict(String code, String message) {
        return new CinemaException(HttpStatus.CONFLICT, code, message);
    }

    @ExceptionHandler(CinemaException.class)
    ResponseEntity<ErrorBody> handleCinema(CinemaException ex) {
        return ResponseEntity.status(ex.status()).body(new ErrorBody(ex.code(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(err ->
                fields.putIfAbsent(err.getField(), err.getDefaultMessage() == null ? "Invalid value." : err.getDefaultMessage()));
        return ResponseEntity.badRequest()
                .body(new ErrorBody("VALIDATION_ERROR", "Invalid request.", fields.isEmpty() ? null : fields));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> handleBadInput() {
        return ResponseEntity.badRequest().body(new ErrorBody("VALIDATION_ERROR", "Invalid request."));
    }

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    ResponseEntity<ErrorBody> handleDatabaseUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorBody("SERVICE_UNAVAILABLE", "Cinema management service unavailable."));
    }
}
